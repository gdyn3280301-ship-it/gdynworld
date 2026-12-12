package com.gaodynasty.lordera.creation.mcp;

import com.google.gson.*;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import static com.gaodynasty.lordera.creation.mcp.McpText.tr;

/** External connections are explicit. No discovery traffic is generated at game startup. */
public final class McpClientManager {
    public record RemoteTool(String serverName, String name, String description, JsonObject inputSchema) {
        public RemoteTool { inputSchema = inputSchema.deepCopy(); }
        @Override public JsonObject inputSchema() { return inputSchema.deepCopy(); }
    }
    public record RefreshSummary(int succeeded, int failed, int totalTools) {}
    public record ToolCallResult(boolean success, String text, String error) {}

    private record Catalog(Map<String,Session> sessions, List<RemoteTool> tools) {}
    private static final ExecutorService IO = Executors.newVirtualThreadPerTaskExecutor();
    private static final AtomicLong IDS = new AtomicLong();
    private static volatile Catalog cache = new Catalog(Map.of(),List.of());
    private static CompletableFuture<RefreshSummary> refreshing;
    private static final class Transport {
        static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    }

    private McpClientManager() {}

    public static List<RemoteTool> cachedTools() { return cache.tools(); }

    public static synchronized CompletableFuture<RefreshSummary> refreshAll(McpConfig config) {
        if (refreshing != null && !refreshing.isDone()) return refreshing;
        cache = new Catalog(Map.of(),List.of());
        refreshing = CompletableFuture.supplyAsync(() -> {
            try { config.reloadClients(); }
            catch (Exception ignored) { throw new CompletionException(new IOException(tr("error.config"))); }
            var clients = config.clients().stream().filter(c -> c.enabled).toList();
            var names = new HashSet<String>();
            var duplicates = new HashSet<String>();
            for (var c : clients) if (!names.add(c.name)) duplicates.add(c.name);
            List<CompletableFuture<Session>> jobs = new ArrayList<>();
            for (var c : clients) jobs.add(CompletableFuture.supplyAsync(() -> {
                if (duplicates.contains(c.name)) return null;
                try {
                    var session = new Session(config,c);
                    session.discover();
                    return session;
                } catch (Exception | StackOverflowError ignored) { return null; }
            },IO));
            var sessions = new LinkedHashMap<String,Session>();
            var tools = new ArrayList<RemoteTool>();
            for (var job : jobs) {
                Session session = job.join();
                if (session == null) continue;
                sessions.put(session.name,session);
                tools.addAll(session.tools.values());
            }
            cache = new Catalog(Map.copyOf(sessions),List.copyOf(tools));
            return new RefreshSummary(sessions.size(),clients.size()-sessions.size(),tools.size());
        },IO);
        return refreshing;
    }

    public static CompletableFuture<ToolCallResult> callTool(String serverName, String toolName, JsonObject arguments) {
        Session s = serverName == null ? null : cache.sessions.get(serverName);
        if (s == null || !s.tools.containsKey(toolName))
            return CompletableFuture.completedFuture(new ToolCallResult(false,"",tr("error.tool")));
        var params = new JsonObject();
        params.addProperty("name",toolName);
        params.add("arguments",arguments == null ? new JsonObject() : arguments.deepCopy());
        return CompletableFuture.supplyAsync(() -> {
            try {
                var result = s.rpc("tools/call",params);
                boolean error = result.has("isError") && result.get("isError").getAsBoolean();
                if (error) return new ToolCallResult(false,"",tr("error.remote"));
                var lines = new StringJoiner("\n");
                if (result.has("content")) for (var value : result.getAsJsonArray("content")) {
                    var part = value.getAsJsonObject();
                    if (new JsonPrimitive("text").equals(part.get("type"))) lines.add(part.get("text").getAsString());
                }
                if (lines.length() == 0 && result.has("structuredContent")) lines.add(result.get("structuredContent").toString());
                return new ToolCallResult(true,s.redact(lines.toString()),"");
            } catch (Exception | StackOverflowError ex) {
                String key = ex instanceof TimeoutException || ex instanceof HttpTimeoutException ? "timeout" : "remote";
                return new ToolCallResult(false,"",tr("error." + key));
            }
        },IO);
    }

    static void close() {
        cache = new Catalog(Map.of(),List.of());
        IO.shutdownNow();
    }

    private static final class Session {
        final McpConfig config;
        final String name, token;
        final URI uri;
        final int timeout;
        final Map<String,RemoteTool> tools = new LinkedHashMap<>();
        String sessionId;
        String protocol;

        Session(McpConfig config, McpConfig.Client c) throws IOException {
            this.config = config;
            name = c.name;
            token = c.token();
            uri = URI.create(c.url);
            timeout = Math.clamp(c.timeoutSeconds,1,180);
            if (name == null || name.isBlank() || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getFragment() != null || !Set.of("http","https").contains(uri.getScheme().toLowerCase(Locale.ROOT))
                    || (c.bearerToken != null && c.bearerToken.strip().startsWith("${")
                        && (token.isBlank() || token.startsWith("${")))) throw new IOException();
        }

        String redact(String text) {
            return config.redact(token.isEmpty() ? text : text.replace(token,"***"));
        }

        void discover() throws Exception {
            JsonObject init = JsonParser.parseString("""
                    {"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"lordera-creation","version":"0.1.0"}}
                    """).getAsJsonObject();
            var handshake = rpc("initialize",init);
            protocol = handshake.has("protocolVersion") ? handshake.get("protocolVersion").getAsString() : LocalMcpServer.VERSION;
            if (!Set.of("2025-03-26","2025-06-18","2025-11-25").contains(protocol)) throw new IOException();
            rpc("notifications/initialized",new JsonObject());
            var params = new JsonObject();
            var seen = new HashSet<String>();
            while (true) {
                var page = rpc("tools/list",params);
                for (var item : page.getAsJsonArray("tools")) {
                    var t = item.getAsJsonObject();
                    String id = McpFiles.string(t,"name");
                    String desc = t.has("description") ? t.get("description").getAsString() : "";
                    if (id.isBlank() || tools.containsKey(id) || tools.size() >= 4096) throw new IOException();
                    tools.put(id,new RemoteTool(name,id,redact(desc),t.getAsJsonObject("inputSchema")));
                }
                if (!page.has("nextCursor") || page.get("nextCursor").isJsonNull()) break;
                String cursor = page.get("nextCursor").getAsString();
                if (cursor.isEmpty()) break;
                if (!seen.add(cursor) || seen.size() > 128) throw new IOException();
                params.addProperty("cursor",cursor);
            }
        }

        JsonObject rpc(String method,JsonObject params) throws Exception {
            boolean notification = method.startsWith("notifications/");
            var id = notification ? null : new JsonPrimitive(IDS.incrementAndGet());
            var message = LocalMcpServer.envelope(id);
            message.addProperty("method",method);
            message.add("params",params);
            var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(timeout))
                    .header("Content-Type","application/json")
                    .header("Accept","application/json, text/event-stream");
            if (!token.isEmpty()) request.header("Authorization","Bearer " + token);
            if (sessionId != null) request.header("Mcp-Session-Id",sessionId);
            if (protocol != null) request.header("MCP-Protocol-Version",protocol);
            var body = HttpRequest.BodyPublishers.ofString(message.toString(),StandardCharsets.UTF_8);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeout);
            var pending = Transport.HTTP.sendAsync(request.POST(body).build(),HttpResponse.BodyHandlers.ofInputStream());
            HttpResponse<InputStream> response;
            try { response = pending.get(timeout,TimeUnit.SECONDS); }
            finally { if (!pending.isDone()) pending.cancel(true); }
            try (InputStream in = response.body()) {
                if (response.statusCode() < 200 || response.statusCode() >= 300) throw new IOException();
                if (notification) return new JsonObject();
                if (method.equals("initialize")) sessionId = response.headers().firstValue("Mcp-Session-Id").orElse(null);
                boolean sse = response.headers().firstValue("Content-Type").orElse("")
                        .toLowerCase(Locale.ROOT).startsWith("text/event-stream");
                // Stop after the matching SSE response, even when the server keeps the stream open.
                Future<JsonObject> read = IO.submit(() -> receive(in,sse,id));
                try { return read.get(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS); }
                finally { read.cancel(true); }
            }
        }
    }

    private static JsonObject receive(InputStream in,boolean sse,JsonPrimitive id) throws IOException {
        if (!sse) {
            byte[] data = in.readNBytes(LocalMcpServer.LIMIT+1);
            if (data.length > LocalMcpServer.LIMIT) throw new IOException();
            JsonObject result = match(new String(data,StandardCharsets.UTF_8),id);
            if (result == null) throw new IOException();
            return result;
        }
        var input = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        var line = new StringBuilder();
        var data = new StringBuilder();
        for (int n=0;n<LocalMcpServer.LIMIT;n++) {
            int c = input.read();
            if (c == '\r') continue;
            if (c != '\n' && c != -1) { line.append((char)c); continue; }
            if (line.toString().startsWith("data:")) {
                String field = line.substring(5).stripLeading();
                // Accept complete single-line messages without waiting for a long-lived stream to close.
                if (data.isEmpty() && field.stripTrailing().endsWith("}")) {
                    try {
                        JsonObject result = match(field,id);
                        if (result != null) return result;
                    } catch (JsonParseException incomplete) { data.append(field).append('\n'); }
                } else data.append(field).append('\n');
            }
            if ((line.isEmpty() || c == -1) && !data.isEmpty()) {
                JsonObject result = match(data.toString(),id);
                if (result != null) return result;
                data.setLength(0);
            }
            if (c == -1) break;
            line.setLength(0);
        }
        throw new IOException();
    }

    private static JsonObject match(String json,JsonPrimitive id) throws IOException {
        var value = JsonParser.parseString(json).getAsJsonObject();
        if (!id.equals(value.get("id"))) return null;
        if (!new JsonPrimitive("2.0").equals(value.get("jsonrpc")) || value.has("error")) throw new IOException();
        return value.getAsJsonObject("result");
    }
}
