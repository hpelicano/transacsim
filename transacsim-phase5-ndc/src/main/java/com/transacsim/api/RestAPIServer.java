package com.transacsim.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.transacsim.db.TransactionDAO;
import com.transacsim.model.Transaction;
import com.transacsim.network.ConnectionManager;
import com.transacsim.network.HostConnection;
import com.transacsim.protocol.MessageParser;
import com.transacsim.protocol.ParserRegistry;
import com.transacsim.util.JsonStreamConverter;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.*;
import io.netty.util.CharsetUtil;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Embedded REST API Server.
 *
 * Exposes TransacSim operations via HTTP so external tools
 * (Postman, Jenkins, scripts) can trigger transactions programmatically.
 *
 * Endpoints:
 * GET  /api/status                  — Server status and active connections
 * GET  /api/transactions             — List all transaction templates
 * GET  /api/transactions/{id}        — Get a transaction by ID
 * POST /api/send                     — Send a transaction to a connected host
 * POST /api/parse                    — Parse a raw message string
 * POST /api/convert/json-to-stream   — Convert JSON payload to raw stream
 * POST /api/convert/stream-to-json   — Convert raw stream to JSON
 * GET  /api/connections              — List active connections
 */
public class RestAPIServer {

    private static final Logger log = LogManager.getLogger(RestAPIServer.class);
    private static final ObjectMapper mapper = new ObjectMapper();

    private final int port;
    private NioEventLoopGroup bossGroup;
    private NioEventLoopGroup workerGroup;
    private Channel serverChannel;
    private volatile boolean running = false;

    private final TransactionDAO txDao = new TransactionDAO();
    private final JsonStreamConverter converter = new JsonStreamConverter();

    public RestAPIServer(int port) {
        this.port = port;
    }

    public void start() throws Exception {
        if (running) throw new IllegalStateException("REST API already running");

        bossGroup = new NioEventLoopGroup(1);
        workerGroup = new NioEventLoopGroup(4);

        ServerBootstrap b = new ServerBootstrap();
        b.group(bossGroup, workerGroup)
            .channel(NioServerSocketChannel.class)
            .childHandler(new ChannelInitializer<SocketChannel>() {
                @Override
                protected void initChannel(SocketChannel ch) {
                    ch.pipeline().addLast(
                        new HttpServerCodec(),
                        new HttpObjectAggregator(65536),
                        new RestRequestHandler()
                    );
                }
            });

        serverChannel = b.bind(port).sync().channel();
        running = true;
        log.info("REST API Server started on port {}", port);
    }

    public void stop() {
        if (!running) return;
        running = false;
        if (serverChannel != null) serverChannel.close();
        if (bossGroup != null) bossGroup.shutdownGracefully();
        if (workerGroup != null) workerGroup.shutdownGracefully();
        log.info("REST API Server stopped");
    }

    public boolean isRunning() { return running; }
    public int getPort() { return port; }

    // ---- Request Handler ----

    private class RestRequestHandler extends SimpleChannelInboundHandler<FullHttpRequest> {

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest req) {
            String uri = req.uri();
            String method = req.method().name();
            String body = req.content().toString(CharsetUtil.UTF_8);

            log.debug("REST {} {}", method, uri);

            try {
                String responseJson = route(method, uri, body);
                sendResponse(ctx, HttpResponseStatus.OK, responseJson);
            } catch (NotFoundException e) {
                sendResponse(ctx, HttpResponseStatus.NOT_FOUND,
                    error("Not found: " + e.getMessage()));
            } catch (BadRequestException e) {
                sendResponse(ctx, HttpResponseStatus.BAD_REQUEST,
                    error("Bad request: " + e.getMessage()));
            } catch (Exception e) {
                log.error("REST handler error", e);
                sendResponse(ctx, HttpResponseStatus.INTERNAL_SERVER_ERROR,
                    error("Internal error: " + e.getMessage()));
            }
        }

        private String route(String method, String uri, String body) throws Exception {
            // Strip query string
            String path = uri.contains("?") ? uri.substring(0, uri.indexOf('?')) : uri;

            // GET /api/status
            if ("GET".equals(method) && path.equals("/api/status")) {
                return mapper.writeValueAsString(Map.of(
                    "status", "running",
                    "version", "1.0.0",
                    "activeConnections", ConnectionManager.getInstance().getActiveCount(),
                    "timestamp", System.currentTimeMillis()
                ));
            }

            // GET /api/connections
            if ("GET".equals(method) && path.equals("/api/connections")) {
                List<Map<String, Object>> conns = new ArrayList<>();
                for (HostConnection conn : ConnectionManager.getInstance().getAllConnections()) {
                    conns.add(Map.of(
                        "id", conn.getProfile().getId(),
                        "name", conn.getProfile().getName(),
                        "host", conn.getProfile().getHost(),
                        "port", conn.getProfile().getPort(),
                        "mode", conn.getProfile().getMode().name(),
                        "protocol", conn.getProfile().getProtocol().name(),
                        "connected", conn.isConnected()
                    ));
                }
                return mapper.writeValueAsString(conns);
            }

            // GET /api/transactions
            if ("GET".equals(method) && path.equals("/api/transactions")) {
                List<Transaction> txList = txDao.findAll(null, null);
                return mapper.writeValueAsString(txList);
            }

            // GET /api/transactions/{id}
            if ("GET".equals(method) && path.startsWith("/api/transactions/")) {
                String idStr = path.substring("/api/transactions/".length());
                long id = Long.parseLong(idStr);
                return mapper.writeValueAsString(
                    txDao.findById(id).orElseThrow(() -> new NotFoundException("Transaction " + id)));
            }

            // POST /api/send
            if ("POST".equals(method) && path.equals("/api/send")) {
                return handleSend(body);
            }

            // POST /api/parse
            if ("POST".equals(method) && path.equals("/api/parse")) {
                return handleParse(body);
            }

            // POST /api/convert/json-to-stream
            if ("POST".equals(method) && path.equals("/api/convert/json-to-stream")) {
                return handleJsonToStream(body);
            }

            // POST /api/convert/stream-to-json
            if ("POST".equals(method) && path.equals("/api/convert/stream-to-json")) {
                return handleStreamToJson(body);
            }

            throw new NotFoundException(path);
        }

        @SuppressWarnings("unchecked")
        private String handleSend(String body) throws Exception {
            Map<String, Object> req = mapper.readValue(body, Map.class);

            String connectionId = (String) req.get("connectionId");
            String protocol = (String) req.getOrDefault("protocol", "ISO8583");
            Object txIdObj = req.get("transactionId");

            HostConnection conn = null;

            if (connectionId != null) {
                conn = ConnectionManager.getInstance().getConnection(connectionId);
            } else {
                // Use first available connection
                conn = ConnectionManager.getInstance().getAllConnections()
                    .stream().findFirst().orElse(null);
            }

            if (conn == null) throw new BadRequestException("No active connection found");

            // Get payload
            String payload;
            if (txIdObj != null) {
                long txId = ((Number) txIdObj).longValue();
                Transaction tx = txDao.findById(txId)
                    .orElseThrow(() -> new NotFoundException("Transaction " + txId));
                payload = ParserRegistry.getParser(tx.getProtocol()).build(tx);
            } else if (req.containsKey("payload")) {
                payload = (String) req.get("payload");
            } else if (req.containsKey("fields")) {
                Map<String, String> fields = (Map<String, String>) req.get("fields");
                payload = converter.jsonToStream(mapper.writeValueAsString(fields), protocol);
            } else {
                throw new BadRequestException("Provide 'transactionId', 'payload', or 'fields'");
            }

            long start = System.currentTimeMillis();
            String response = conn.sendAndReceive(payload, UUID.randomUUID().toString(),
                conn.getProfile().getReadTimeoutMs());
            long elapsed = System.currentTimeMillis() - start;

            // Parse response
            Map<String, Object> respMap = new LinkedHashMap<>();
            respMap.put("success", true);
            respMap.put("responseTimeMs", elapsed);
            respMap.put("rawResponse", response);

            try {
                Transaction respTx = ParserRegistry.getParser(protocol).parse(response);
                respMap.put("responseFields", respTx.getFields());
                respMap.put("responseCode", respTx.getField("DE39"));
            } catch (Exception e) {
                respMap.put("parseError", e.getMessage());
            }

            return mapper.writeValueAsString(respMap);
        }

        @SuppressWarnings("unchecked")
        private String handleParse(String body) throws Exception {
            Map<String, String> req = mapper.readValue(body, Map.class);
            String rawMessage = req.get("message");
            String protocol = req.getOrDefault("protocol", "ISO8583");
            if (rawMessage == null) throw new BadRequestException("'message' field required");

            MessageParser parser = ParserRegistry.getParser(protocol);
            Transaction tx = parser.parse(rawMessage);

            return mapper.writeValueAsString(Map.of(
                "protocol", protocol,
                "messageType", tx.getMessageType(),
                "fields", tx.getFields(),
                "formatted", parser.format(rawMessage)
            ));
        }

        @SuppressWarnings("unchecked")
        private String handleJsonToStream(String body) throws Exception {
            Map<String, Object> req = mapper.readValue(body, Map.class);
            String jsonPayload = req.containsKey("fields")
                ? mapper.writeValueAsString(req.get("fields"))
                : (String) req.get("json");
            String protocol = (String) req.getOrDefault("protocol", "ISO8583");
            if (jsonPayload == null) throw new BadRequestException("'fields' or 'json' required");

            String stream = converter.jsonToStream(jsonPayload, protocol);
            return mapper.writeValueAsString(Map.of("stream", stream, "length", stream.length()));
        }

        @SuppressWarnings("unchecked")
        private String handleStreamToJson(String body) throws Exception {
            Map<String, String> req = mapper.readValue(body, Map.class);
            String stream = req.get("stream");
            String protocol = req.getOrDefault("protocol", "ISO8583");
            if (stream == null) throw new BadRequestException("'stream' field required");

            String json = converter.streamToJson(stream, protocol);
            return mapper.writeValueAsString(Map.of("fields", mapper.readValue(json, Map.class)));
        }

        private void sendResponse(ChannelHandlerContext ctx, HttpResponseStatus status, String json) {
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            FullHttpResponse response = new DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1, status, Unpooled.wrappedBuffer(bytes));
            response.headers().set(HttpHeaderNames.CONTENT_TYPE, "application/json; charset=UTF-8");
            response.headers().set(HttpHeaderNames.CONTENT_LENGTH, bytes.length);
            response.headers().set(HttpHeaderNames.ACCESS_CONTROL_ALLOW_ORIGIN, "*");
            ctx.writeAndFlush(response);
        }

        private String error(String message) {
            try {
                return mapper.writeValueAsString(Map.of("error", message));
            } catch (Exception e) {
                return "{\"error\":\"" + message + "\"}";
            }
        }
    }

    // ---- Exceptions ----
    static class NotFoundException extends RuntimeException { NotFoundException(String m) { super(m); } }
    static class BadRequestException extends RuntimeException { BadRequestException(String m) { super(m); } }
}
