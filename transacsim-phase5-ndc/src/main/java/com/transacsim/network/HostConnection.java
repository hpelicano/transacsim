package com.transacsim.network;

import com.transacsim.metrics.MetricsCollector;
import com.transacsim.model.ConnectionProfile;
import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.timeout.ReadTimeoutHandler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Manages a single TCP connection to a host.
 * Uses Netty for non-blocking async I/O.
 * Supports format: [LENGTH_HEADER][PAYLOAD]
 *
 * Auto-reconnect: exponential backoff, max 10 attempts, stops on manual disconnect().
 */
public class HostConnection {

    private static final Logger log = LogManager.getLogger(HostConnection.class);

    // ── Configuration ────────────────────────────────────────
    private final ConnectionProfile profile;

    // ── Netty state ──────────────────────────────────────────
    private NioEventLoopGroup group;
    private Channel channel;

    // ── Connection flags ─────────────────────────────────────
    private final AtomicBoolean connected      = new AtomicBoolean(false);
    private final AtomicBoolean manualStop      = new AtomicBoolean(false); // set only by disconnect()
    private final AtomicBoolean reconnecting    = new AtomicBoolean(false);
    private final AtomicInteger reconnectAttempt = new AtomicInteger(0);

    // ── Pending requests ─────────────────────────────────────
    private final AtomicLong pendingRequests = new AtomicLong(0);
    private final Map<String, CompletableFuture<String>> pendingResponses = new ConcurrentHashMap<>();

    // ── Reconnect scheduler (single daemon thread) ───────────
    private final ScheduledExecutorService reconnectScheduler =
        Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "Reconnect-" + System.identityHashCode(this));
            t.setDaemon(true);
            return t;
        });

    // ── Reconnect constants ──────────────────────────────────
    private static final int  MAX_ATTEMPTS      = 10;
    private static final long BASE_DELAY_MS     = 3_000L;   // 3 s
    private static final long MAX_DELAY_MS      = 60_000L;  // 60 s cap

    // ── Listeners ────────────────────────────────────────────
    private Consumer<String> onMessageReceived;
    private Consumer<String> onConnectionEvent;
    private Consumer<String> onError;

    // ─────────────────────────────────────────────────────────

    public HostConnection(ConnectionProfile profile) {
        this.profile = profile;
    }

    // ════════════════════════════════════════════════════════
    //  PUBLIC API
    // ════════════════════════════════════════════════════════

    /** Connect to the host. Returns true if successful. */
    public boolean connect() {
        if (connected.get()) return true;

        // Tear down any leftover Netty group from a previous attempt
        destroyNetty();

        group = new NioEventLoopGroup(2);
        Bootstrap bootstrap = new Bootstrap()
            .group(group)
            .channel(NioSocketChannel.class)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, profile.getConnectTimeoutMs())
            .option(ChannelOption.SO_KEEPALIVE, true)
            .option(ChannelOption.TCP_NODELAY, true)
            .handler(new ChannelInitializer<SocketChannel>() {
                @Override
                protected void initChannel(SocketChannel ch) {
                    ch.pipeline().addLast(
                        new ReadTimeoutHandler(Math.max(1, profile.getReadTimeoutMs() / 1000)),
                        new MessageFrameDecoder(profile),
                        new SimpleChannelInboundHandler<String>() {
                            @Override
                            protected void channelRead0(ChannelHandlerContext ctx, String msg) {
                                handleIncomingMessage(msg);
                            }
                            @Override
                            public void channelInactive(ChannelHandlerContext ctx) {
                                handleDisconnect("Connection closed by remote host");
                            }
                            @Override
                            public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
                                handleError(cause.getMessage());
                                ctx.close();
                            }
                        }
                    );
                }
            });

        try {
            ChannelFuture future = bootstrap.connect(profile.getHost(), profile.getPort()).sync();
            if (future.isSuccess()) {
                channel = future.channel();
                connected.set(true);
                reconnecting.set(false);
                reconnectAttempt.set(0);
                log.info("Connected to {}:{} [{}]", profile.getHost(), profile.getPort(), profile.getMode());
                notifyEvent("CONNECTED");
                return true;
            }
        } catch (Exception e) {
            log.warn("Connection attempt failed to {}:{} — {}",
                profile.getHost(), profile.getPort(), e.getMessage());
            // Destroy the group that was just created — scheduleReconnect will create a new one
            destroyNetty();
        }
        return false;
    }

    /** Send a message and wait for the response (blocking with timeout). */
    public String sendAndReceive(String payload, String correlationId, long timeoutMs) throws Exception {
        if (!connected.get()) throw new IllegalStateException("Not connected");

        CompletableFuture<String> future = new CompletableFuture<>();
        pendingResponses.put(correlationId, future);
        pendingRequests.incrementAndGet();

        try {
            sendRaw(payload);
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            MetricsCollector.getInstance().recordTransaction(timeoutMs, false, true);
            throw new TimeoutException("No response in " + timeoutMs + "ms");
        } finally {
            pendingResponses.remove(correlationId);
            pendingRequests.decrementAndGet();
        }
    }

    /** Fire-and-forget. */
    public void sendAsync(String payload) {
        if (!connected.get()) throw new IllegalStateException("Not connected");
        sendRaw(payload);
    }

    /** Send with a CompletableFuture for the response. */
    public CompletableFuture<String> sendWithCallback(String payload, String correlationId) {
        if (!connected.get()) {
            CompletableFuture<String> failed = new CompletableFuture<>();
            failed.completeExceptionally(new IllegalStateException("Not connected"));
            return failed;
        }
        CompletableFuture<String> future = new CompletableFuture<>();
        pendingResponses.put(correlationId, future);
        pendingRequests.incrementAndGet();
        future.whenComplete((r, e) -> pendingRequests.decrementAndGet());
        sendRaw(payload);
        return future;
    }

    /** Intentional disconnect — stops auto-reconnect. */
    public void disconnect() {
        manualStop.set(true);       // MUST be set before anything else
        reconnecting.set(false);
        reconnectAttempt.set(0);

        failPendingRequests("User disconnected");

        if (channel != null) {
            channel.close();
            channel = null;
        }
        destroyNetty();

        log.info("Disconnected from {}:{} (user initiated)", profile.getHost(), profile.getPort());
        notifyEvent("DISCONNECTED:User initiated");
    }

    /** Verify if the channel is still open and active. */
    public boolean testConnection() {
        return connected.get() && channel != null && channel.isActive();
    }

    // ════════════════════════════════════════════════════════
    //  INTERNAL — incoming messages
    // ════════════════════════════════════════════════════════

    private void handleIncomingMessage(String message) {
        log.debug("RECV [{}:{}]: {}", profile.getHost(), profile.getPort(), message);

        if (onMessageReceived != null) onMessageReceived.accept(message);

        if (!pendingResponses.isEmpty()) {
            String correlationId = pendingResponses.keySet().iterator().next();
            CompletableFuture<String> future = pendingResponses.remove(correlationId);
            if (future != null) {
                MetricsCollector.getInstance().recordTransaction(0, true, false);
                future.complete(message);
            }
        }
    }

    // ════════════════════════════════════════════════════════
    //  INTERNAL — disconnect + reconnect
    // ════════════════════════════════════════════════════════

    private void handleDisconnect(String reason) {
        // Ignore if we already knew we were disconnected
        if (!connected.compareAndSet(true, false)) return;

        log.warn("Disconnected from {}:{} — {}", profile.getHost(), profile.getPort(), reason);
        notifyEvent("DISCONNECTED:" + reason);
        failPendingRequests("Connection lost: " + reason);

        // Only auto-reconnect if: feature is on AND user did not call disconnect()
        if (profile.isAutoReconnect() && !manualStop.get()) {
            triggerReconnect();
        }
    }

    /**
     * Entry point for the reconnect loop.
     * Uses the persistent reconnectScheduler — never shuts it down between attempts.
     */
    private void triggerReconnect() {
        // Guard: don't stack multiple reconnect loops
        if (!reconnecting.compareAndSet(false, true)) return;

        reconnectAttempt.set(0);
        scheduleNextAttempt();
    }

    private void scheduleNextAttempt() {
        int attempt = reconnectAttempt.incrementAndGet();

        if (manualStop.get()) {
            reconnecting.set(false);
            log.info("Auto-reconnect cancelled (manual disconnect) for {}:{}", profile.getHost(), profile.getPort());
            return;
        }

        if (attempt > MAX_ATTEMPTS) {
            reconnecting.set(false);
            log.error("Auto-reconnect: gave up after {} attempts for {}:{}",
                MAX_ATTEMPTS, profile.getHost(), profile.getPort());
            notifyEvent("RECONNECT_FAILED:Max " + MAX_ATTEMPTS + " attempts reached");
            return;
        }

        // Exponential backoff: 3s, 6s, 12s, 24s, 48s, 60s, 60s ...
        long delayMs = Math.min(BASE_DELAY_MS * (1L << (attempt - 1)), MAX_DELAY_MS);
        log.info("Auto-reconnect: attempt {}/{} in {} ms  [{}:{}]",
            attempt, MAX_ATTEMPTS, delayMs, profile.getHost(), profile.getPort());
        notifyEvent("RECONNECTING:Attempt " + attempt + "/" + MAX_ATTEMPTS);

        // Schedule on the persistent scheduler — DO NOT shut it down between attempts
        reconnectScheduler.schedule(this::doReconnectAttempt, delayMs, TimeUnit.MILLISECONDS);
    }

    /** Called by the scheduler for each attempt. */
    private void doReconnectAttempt() {
        if (manualStop.get()) {
            reconnecting.set(false);
            return;
        }

        log.info("Auto-reconnect: trying {}:{} ...", profile.getHost(), profile.getPort());

        boolean success = connect();   // connect() destroys old Netty group internally

        if (success) {
            // reconnecting is cleared inside connect() on success — nothing to do here
            log.info("Auto-reconnect: reconnected successfully to {}:{}", profile.getHost(), profile.getPort());
            notifyEvent("RECONNECTED");
        } else {
            // Schedule next attempt (reconnecting is still true)
            scheduleNextAttempt();
        }
    }

    // ════════════════════════════════════════════════════════
    //  INTERNAL — utilities
    // ════════════════════════════════════════════════════════

    private void sendRaw(String payload) {
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
        byte[] header = buildLengthHeader(payloadBytes.length);
        ByteBuf buf = Unpooled.buffer(header.length + payloadBytes.length);
        buf.writeBytes(header);
        buf.writeBytes(payloadBytes);
        channel.writeAndFlush(buf);
        log.debug("SENT [{}:{}] {} bytes", profile.getHost(), profile.getPort(), payloadBytes.length);
    }

    private byte[] buildLengthHeader(int length) {
        switch (profile.getLengthFormat()) {
            case ASCII_4:  return String.format("%04d", length).getBytes(StandardCharsets.UTF_8);
            case ASCII_2:  return String.format("%02d", length).getBytes(StandardCharsets.UTF_8);
            case BINARY_2: return new byte[]{ (byte)((length >> 8) & 0xFF), (byte)(length & 0xFF) };
            case BINARY_4: return new byte[]{
                (byte)((length >> 24) & 0xFF), (byte)((length >> 16) & 0xFF),
                (byte)((length >>  8) & 0xFF), (byte)(length & 0xFF) };
            case NONE:
            default: return new byte[0];
        }
    }

    private void failPendingRequests(String reason) {
        if (!pendingResponses.isEmpty()) {
            pendingResponses.values().forEach(f ->
                f.completeExceptionally(new Exception(reason)));
            pendingResponses.clear();
        }
    }

    /** Shut down the Netty event loop group without touching the reconnect scheduler. */
    private void destroyNetty() {
        if (group != null) {
            try { group.shutdownGracefully(0, 200, TimeUnit.MILLISECONDS).sync(); }
            catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            group = null;
        }
    }

    private void handleError(String message) {
        log.error("Network error [{}:{}]: {}", profile.getHost(), profile.getPort(), message);
        if (onError != null) onError.accept(message);
    }

    private void notifyEvent(String event) {
        if (onConnectionEvent != null) onConnectionEvent.accept(event);
    }

    // ════════════════════════════════════════════════════════
    //  GETTERS
    // ════════════════════════════════════════════════════════

    public boolean isConnected()    { return connected.get(); }
    public boolean isReconnecting() { return reconnecting.get(); }
    public int  getReconnectAttempt(){ return reconnectAttempt.get(); }
    public ConnectionProfile getProfile() { return profile; }
    public long getPendingRequests() { return pendingRequests.get(); }

    /**
     * Block the calling thread until the connection is active or the timeout expires.
     * Useful for Replay / Stress engines that run in background threads and need to wait
     * during a transient reconnect without failing the transaction immediately.
     *
     * @param timeoutMs max time to wait in milliseconds
     * @return true if connected within the timeout, false if timeout expired
     */
    public boolean waitUntilConnected(long timeoutMs) {
        if (connected.get()) return true;
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (connected.get()) return true;
            try { Thread.sleep(200); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return connected.get();
    }

    public void setOnMessageReceived(Consumer<String> h) { this.onMessageReceived = h; }
    public void setOnConnectionEvent(Consumer<String> h) { this.onConnectionEvent = h; }
    public void setOnError(Consumer<String> h)           { this.onError = h; }
}
