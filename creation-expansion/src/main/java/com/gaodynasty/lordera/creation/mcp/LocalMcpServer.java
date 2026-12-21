package com.gaodynasty.lordera.creation.mcp;

import com.google.gson.*;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.gaodynasty.lordera.creation.mcp.McpText.tr;

public final class LocalMcpServer {
    static final String VERSION = "2025-03-26";
    static final int LIMIT = 4 * 1024 * 1024;
    private static HttpServer server;
    private static ExecutorService workers;
    private static AtomicBoolean active;

    private LocalMcpServer() {}

    static synchronized void stop() {
        if (active != null) active.set(false);
        if (server != null) server.stop(0);
        if (workers != null) workers.shutdownNow();
        server = null;
        workers = null;
    }

    static synchronized boolean restart(McpConfig config, McpTools tools) {
        stop();
        config.activePort = 0;
        if (!config.serverEnabled) return true;
        int requested = config.serverPort;
        try {
            int preferred = requested == 0 ? config.lastAutoPort : requested;
            server = bindWithFallback(preferred >= 1024 && preferred <= 65535 ? preferred : 0);
            int actual = server.getAddress().getPort();
            config.activePort = actual;
            workers = Executors.newVirtualThreadPerTaskExecutor();
            server.setExecutor(workers);
            var valid = new AtomicBoolean(true);
            active = valid;
            var permits = new Semaphore(8);
            byte[] auth = ("Bearer " + config.serverToken).getBytes(StandardCharsets.UTF_8);
            server.createContext("/mcp", exchange -> {
                try (exchange) {
                    if (!permits.tryAcquire()) { exchange.sendResponseHeaders(503, -1); return; }
                    try {
                        handle(exchange, auth, tools, valid);
                    } finally {
                        permits.release();
                    }
                }
            });
            server.start();
            if (requested == 0 && config.lastAutoPort != actual) {
                config.lastAutoPort = actual;
                config.save();
            }
            return true;
        } catch (IOException | RuntimeException ex) {
            com.mojang.logging.LogUtils.getLogger().warn("Failed to start local MCP server on 127.0.0.1:{}", requested, ex);
            config.activePort = 0;
            stop();
            return false;
        }
    }

    private static HttpServer bindWithFallback(int requested) throws IOException {
        if (requested <= 0) {
            return HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 16);
        }
        try {
            return HttpServer.create(new InetSocketAddress("127.0.0.1", requested), 16);
        } catch (IOException first) {
            com.mojang.logging.LogUtils.getLogger().warn(
                    "Port 127.0.0.1:{} unavailable ({}), falling back to an OS-assigned loopback port",
                    requested, first.getMessage());
            return HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 16);
        }
    }

    private static void handle(HttpExchange x, byte[] expected, McpTools tools, AtomicBoolean valid) throws IOException {
        var headers = x.getRequestHeaders();
        var reply = x.getResponseHeaders();
        reply.set("Cache-Control", "no-store");
        if (!"/mcp".equals(x.getRequestURI().getRawPath())) { x.sendResponseHeaders(404,-1); return; }
        String auth = headers.getFirst("Authorization");
        if (auth == null || !MessageDigest.isEqual(expected, auth.getBytes(StandardCharsets.UTF_8))) {
            reply.set("WWW-Authenticate", "Bearer");
            x.sendResponseHeaders(401,-1);
            return;
        }
        String host = "127.0.0.1:" + x.getLocalAddress().getPort();
        String local = "localhost:" + x.getLocalAddress().getPort();
        String reqHost = headers.getFirst("Host");
        String origin = headers.getFirst("Origin");
        if ((!host.equals(reqHost) && !local.equalsIgnoreCase(reqHost))
                || (origin != null && !origin.equals("http://" + host) && !origin.equals("http://" + local))) {
            x.sendResponseHeaders(403,-1);
            return;
        }
        String method = x.getRequestMethod();
        if ("DELETE".equals(method)) {
            x.sendResponseHeaders(204, -1);
            return;
        }
        if (!"POST".equals(method)) {
            reply.set("Allow","POST, DELETE");
            x.sendResponseHeaders(405,-1);
            return;
        }
        byte[] data = x.getRequestBody().readNBytes(LIMIT + 1);
        if (data.length > LIMIT) { x.sendResponseHeaders(413,-1); return; }
        JsonElement result;
        try {
            String body = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
            var input = JsonParser.parseString(body);
            if (input.isJsonArray() && !input.getAsJsonArray().isEmpty()) {
                var array = new JsonArray();
                if (input.getAsJsonArray().size() > 64) { x.sendResponseHeaders(413,-1); return; }
                for (var message : input.getAsJsonArray()) {
                    var response = dispatch(message, tools, valid);
                    if (response != null) array.add(response);
                }
                result = array.isEmpty() ? null : array;
            } else result = dispatch(input, tools, valid);
        } catch (JsonParseException | java.nio.charset.CharacterCodingException | StackOverflowError ignored) {
            result = error(JsonNull.INSTANCE,-32700,"parse");
        }
        if (result == null) { x.sendResponseHeaders(202,-1); return; }
        byte[] response = McpConfig.JSON.toJson(result).getBytes(StandardCharsets.UTF_8);
        reply.set("Content-Type", "application/json; charset=utf-8");
        x.sendResponseHeaders(200, response.length);
        x.getResponseBody().write(response);
    }

    private static JsonObject dispatch(JsonElement message, McpTools tools, AtomicBoolean valid) {
        if (!message.isJsonObject()) return error(JsonNull.INSTANCE,-32600,"request");
        var request = message.getAsJsonObject();
        var id = request.get("id");
        if (!new JsonPrimitive("2.0").equals(request.get("jsonrpc"))
                || (id != null && !(id instanceof JsonPrimitive p && (p.isString() || p.isNumber()))))
            return error(JsonNull.INSTANCE,-32600,"request");
        if (!(request.get("method") instanceof JsonPrimitive m && m.isString())) {
            if (request.has("result") || request.has("error")) return null;
            return error(JsonNull.INSTANCE,-32600,"request");
        }
        // Notifications never execute tools, even if a caller omits an id by mistake.
        if (id == null) return null;
        if (!valid.get()) return error(id,-32603,"stopped");
        try {
            var result = switch (m.getAsString()) {
                case "initialize" -> {
                    var info = new JsonObject();
                    info.addProperty("protocolVersion",VERSION);
                    var capabilities = new JsonObject();
                    capabilities.add("tools",new JsonObject());
                    info.add("capabilities",capabilities);
                    var serverInfo = new JsonObject();
                    serverInfo.addProperty("name","lordera-creation");
                    serverInfo.addProperty("version",java.util.Objects.requireNonNullElse(
                            LocalMcpServer.class.getPackage().getImplementationVersion(),"dev"));
                    info.add("serverInfo",serverInfo);
                    yield info;
                }
                case "ping" -> new JsonObject();
                case "tools/list" -> tools.list();
                case "tools/call" -> tools.call(request.getAsJsonObject("params"), valid);
                default -> null;
            };
            if (result == null) return error(id,-32601,"method");
            var response = envelope(id);
            response.add("result", result);
            return response;
        } catch (RuntimeException ignored) {
            return error(id, -32602, "params");
        }
    }

    static JsonObject envelope(JsonElement id) {
        var obj = new JsonObject();
        obj.addProperty("jsonrpc", "2.0");
        if (id != null) obj.add("id", id);
        return obj;
    }

    private static JsonObject error(JsonElement id, int code, String key) {
        var response = envelope(id);
        var error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", tr("error." + key));
        response.add("error", error);
        return response;
    }
}
