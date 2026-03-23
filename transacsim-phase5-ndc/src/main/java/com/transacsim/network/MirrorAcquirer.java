package com.transacsim.network;

import com.transacsim.model.ConnectionProfile;
import com.transacsim.model.Transaction;
import com.transacsim.protocol.MessageParser;
import com.transacsim.protocol.ParserRegistry;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Mirror Acquirer — Embedded TCP server that listens for incoming connections
 * and responds automatically with configurable response rules.
 *
 * Allows testing Emitter behavior without a real host:
 * - Always approve
 * - Always decline
 * - Custom rules per MTI / field values
 * - Configurable delay simulation
 * - Random decline rate for stress testing
 */
public class MirrorAcquirer {

    private static final Logger log = LogManager.getLogger(MirrorAcquirer.class);

    private final int listenPort;
    private final ConnectionProfile.Protocol protocol;
    private final ConnectionProfile.LengthFormat lengthFormat;

    private NioEventLoopGroup bossGroup;
    private NioEventLoopGroup workerGroup;
    private Channel serverChannel;
    private volatile boolean running = false;

    // Stats
    private final AtomicLong totalReceived = new AtomicLong();
    private final AtomicLong totalResponded = new AtomicLong();

    // Active client channels
    private final Set<Channel> clientChannels = ConcurrentHashMap.newKeySet();

    // Response rules
    private ResponseMode responseMode = ResponseMode.APPROVE_ALL;
    private int declineRate = 0;             // 0-100%
    private long simulatedDelayMs = 0;
    private String customApproveCode = "00";
    private String customDeclineCode = "51";
    private BiFunction<Transaction, String, String> customResponseBuilder = null;

    // Listeners
    private Consumer<String> onMessageReceived;
    private Consumer<String> onEvent;

    public enum ResponseMode {
        APPROVE_ALL,     // Always respond with approval (RC=00)
        DECLINE_ALL,     // Always respond with decline
        RANDOM_DECLINE,  // Decline `declineRate`% of requests
        CUSTOM_RULES,    // Use custom response builder
        ECHO             // Echo the request back as response
    }

    public MirrorAcquirer(int listenPort, ConnectionProfile.Protocol protocol,
                          ConnectionProfile.LengthFormat lengthFormat) {
        this.listenPort = listenPort;
        this.protocol = protocol;
        this.lengthFormat = lengthFormat;
    }

    /**
     * Start listening on the configured port.
     */
    public void start() throws Exception {
        if (running) throw new IllegalStateException("Mirror Acquirer already running");

        bossGroup = new NioEventLoopGroup(1);
        workerGroup = new NioEventLoopGroup(4);

        ServerBootstrap bootstrap = new ServerBootstrap();
        bootstrap.group(bossGroup, workerGroup)
            .channel(NioServerSocketChannel.class)
            .childOption(ChannelOption.TCP_NODELAY, true)
            .childOption(ChannelOption.SO_KEEPALIVE, true)
            .childHandler(new ChannelInitializer<SocketChannel>() {
                @Override
                protected void initChannel(SocketChannel ch) {
                    ch.pipeline().addLast(
                        new MessageFrameDecoder(buildProfile()),
                        new MirrorHandler()
                    );
                }
            });

        serverChannel = bootstrap.bind(listenPort).sync().channel();
        running = true;
        log.info("Mirror Acquirer started on port {} [{}/{}]", listenPort, protocol, responseMode);
        notifyEvent("STARTED:port=" + listenPort);
    }

    public void stop() {
        if (!running) return;
        running = false;
        clientChannels.forEach(Channel::close);
        clientChannels.clear();
        if (serverChannel != null) serverChannel.close();
        if (bossGroup != null) bossGroup.shutdownGracefully();
        if (workerGroup != null) workerGroup.shutdownGracefully();
        log.info("Mirror Acquirer stopped");
        notifyEvent("STOPPED");
    }

    private ConnectionProfile buildProfile() {
        ConnectionProfile p = new ConnectionProfile();
        p.setProtocol(protocol);
        p.setLengthFormat(lengthFormat);
        return p;
    }

    // ---- Inner Handler ----

    private class MirrorHandler extends SimpleChannelInboundHandler<String> {

        @Override
        public void channelActive(ChannelHandlerContext ctx) {
            clientChannels.add(ctx.channel());
            String remote = ctx.channel().remoteAddress().toString();
            log.info("Mirror: client connected: {}", remote);
            notifyEvent("CLIENT_CONNECTED:" + remote);
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) {
            clientChannels.remove(ctx.channel());
            notifyEvent("CLIENT_DISCONNECTED");
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, String message) throws Exception {
            totalReceived.incrementAndGet();
            log.debug("Mirror RECV: {}", message);

            if (onMessageReceived != null) onMessageReceived.accept(message);

            if (simulatedDelayMs > 0) {
                Thread.sleep(simulatedDelayMs);
            }

            String response = buildResponse(message);
            if (response != null) {
                sendResponse(ctx, response);
                totalResponded.incrementAndGet();
            }
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            log.warn("Mirror handler error: {}", cause.getMessage());
            ctx.close();
        }
    }

    private String buildResponse(String requestMessage) {
        MessageParser parser = ParserRegistry.getParser(protocol.name());

        Transaction request;
        try {
            request = parser.parse(requestMessage);
        } catch (Exception e) {
            log.warn("Mirror: could not parse request: {}", e.getMessage());
            return null;
        }

        if (responseMode == ResponseMode.ECHO) return requestMessage;
        if (responseMode == ResponseMode.CUSTOM_RULES && customResponseBuilder != null) {
            return customResponseBuilder.apply(request, requestMessage);
        }

        // Determine approval/decline
        boolean approve = switch (responseMode) {
            case APPROVE_ALL -> true;
            case DECLINE_ALL -> false;
            case RANDOM_DECLINE -> Math.random() * 100 >= declineRate;
            default -> true;
        };

        return buildStandardResponse(request, parser, approve);
    }

    private String buildStandardResponse(Transaction request, MessageParser parser, boolean approve) {
        try {
            // Build response transaction (mirror of request with response fields)
            Transaction response = new Transaction();
            response.setProtocol(request.getProtocol());

            // Copy key fields from request
            Map<String, String> reqFields = request.getFields();
            Map<String, String> respFields = new LinkedHashMap<>(reqFields);

            // Set response-specific fields based on protocol
            if (protocol == ConnectionProfile.Protocol.ISO8583) {
                // Change MTI: 0200→0210, 0100→0110, 0800→0810
                String mti = reqFields.getOrDefault("MTI", "0200");
                String responseMti = mti.substring(0, 2) + "1" + mti.charAt(3);
                respFields.put("MTI", responseMti);
                response.setMessageType(responseMti);

                // Set response code
                respFields.put("DE39", approve ? customApproveCode : customDeclineCode);

                // Generate auth code if approving
                if (approve) {
                    respFields.put("DE38", String.format("%06d",
                        (int)(Math.random() * 1000000)));
                }

            } else {
                // Generic: set RESP_CODE or RESPONSE field
                respFields.put("RESP_CODE", approve ? customApproveCode : customDeclineCode);
                respFields.put("RESPONSE", approve ? customApproveCode : customDeclineCode);
            }

            response.setFields(respFields);
            return parser.build(response);

        } catch (Exception e) {
            log.error("Mirror: error building response: {}", e.getMessage());
            return null;
        }
    }

    private void sendResponse(ChannelHandlerContext ctx, String response) {
        byte[] payload = response.getBytes(StandardCharsets.UTF_8);
        byte[] header = buildLengthHeader(payload.length);
        ByteBuf buf = Unpooled.buffer(header.length + payload.length);
        buf.writeBytes(header);
        buf.writeBytes(payload);
        ctx.writeAndFlush(buf);
        log.debug("Mirror SENT: {}", response);
    }

    private byte[] buildLengthHeader(int length) {
        return switch (lengthFormat) {
            case ASCII_4 -> String.format("%04d", length).getBytes(StandardCharsets.UTF_8);
            case ASCII_2 -> String.format("%02d", length).getBytes(StandardCharsets.UTF_8);
            case BINARY_2 -> new byte[]{(byte)((length >> 8) & 0xFF), (byte)(length & 0xFF)};
            case BINARY_4 -> new byte[]{
                (byte)((length >> 24) & 0xFF), (byte)((length >> 16) & 0xFF),
                (byte)((length >> 8) & 0xFF),  (byte)(length & 0xFF)
            };
            case NONE -> new byte[0];
        };
    }

    private void notifyEvent(String event) {
        if (onEvent != null) onEvent.accept(event);
    }

    // ---- Configuration ----

    public MirrorAcquirer setResponseMode(ResponseMode mode) { this.responseMode = mode; return this; }
    public MirrorAcquirer setDeclineRate(int percent) { this.declineRate = Math.max(0, Math.min(100, percent)); return this; }
    public MirrorAcquirer setSimulatedDelayMs(long ms) { this.simulatedDelayMs = ms; return this; }
    public MirrorAcquirer setCustomApproveCode(String code) { this.customApproveCode = code; return this; }
    public MirrorAcquirer setCustomDeclineCode(String code) { this.customDeclineCode = code; return this; }
    public MirrorAcquirer setCustomResponseBuilder(BiFunction<Transaction, String, String> builder) {
        this.responseMode = ResponseMode.CUSTOM_RULES;
        this.customResponseBuilder = builder;
        return this;
    }
    public MirrorAcquirer setOnMessageReceived(Consumer<String> handler) { this.onMessageReceived = handler; return this; }
    public MirrorAcquirer setOnEvent(Consumer<String> handler) { this.onEvent = handler; return this; }

    // ---- Stats ----

    public boolean isRunning() { return running; }
    public int getListenPort() { return listenPort; }
    public long getTotalReceived() { return totalReceived.get(); }
    public long getTotalResponded() { return totalResponded.get(); }
    public int getActiveClients() { return clientChannels.size(); }
    public ResponseMode getResponseMode() { return responseMode; }
}
