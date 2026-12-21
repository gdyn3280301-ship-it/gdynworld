package com.gaodynasty.lordera.creation.mcp;

import com.gaodynasty.lordera.creation.sync.OpSyncSandbox.Receipt;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class McpCheck {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
    private static JsonObject json(String text) { return JsonParser.parseString(text).getAsJsonObject(); }

    public static void main(String[] args) throws Exception {
        var dir = Files.createTempDirectory(Path.of("build"),"mcp-check-").toRealPath();
        var config = McpConfig.load(dir.resolve("config.json"));
        var files = new McpFiles(dir);
        var save = Files.createDirectories(dir.resolve("saves/demo"));
        Files.writeString(save.resolve("one.txt"),"hello");
        Files.writeString(save.resolve("two.txt"),"password=private_fixture");
        var page = files.listDir(json("{\"path\":\"saves/demo\",\"limit\":1}"));
        check(page.get("nextOffset").getAsInt()==1);
        var next = files.listDir(json("{\"path\":\"saves/demo\",\"limit\":1,\"offset\":1}"));
        check(!next.get("truncated").getAsBoolean() && !next.get("entries").equals(page.get("entries")));
        var rows = files.readMany(json("{\"paths\":[\"saves/demo/one.txt\",\"missing.txt\",\"saves/demo/two.txt\"]}"), config);
        check(rows.size()==3 && rows.get(0).getAsJsonObject().get("content").getAsString().equals("hello"));
        check(rows.get(1).getAsJsonObject().has("error") && !rows.toString().contains("private_fixture"));

        var jobs = new McpTransfers();
        var first = new CompletableFuture<Receipt>();
        var id = jobs.register(first);
        check(!json(jobs.poll(id,0)).get("done").getAsBoolean());
        var second = jobs.register(CompletableFuture.completedFuture(new Receipt(false,1,"previous_pending", List.of())));
        first.complete(new Receipt(true,2,"done",List.of()));
        check(json(jobs.poll(id,1)).get("ok").getAsBoolean());
        check(!json(jobs.poll(second,1)).get("ok").getAsBoolean());

        config.serverEnabled = true;
        try (var http = HttpClient.newHttpClient()) {
            check(LocalMcpServer.restart(config,new McpTools(config,dir)));
            int port = config.activePort;
            check(port > 0 && McpConfig.load(dir.resolve("config.json")).lastAutoPort == port);
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/mcp"))
                    .header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""
                            {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{
                            "name":"lordera_read_files","arguments":{"paths":["saves/demo/one.txt"]}}}
                            """));
            check(http.send(request.build(),HttpResponse.BodyHandlers.discarding()).statusCode()==401);
            request.header("Authorization","Bearer "+config.serverToken);
            var response = http.send(request.build(),HttpResponse.BodyHandlers.ofString());
            check(response.statusCode()==200 && response.body().contains("hello"));
            request.header("Origin","https://example.invalid");
            check(http.send(request.build(),HttpResponse.BodyHandlers.discarding()).statusCode()==403);
        } finally { LocalMcpServer.stop(); }
        System.out.println("PASS MCP paging, batch reads, receipt isolation, loopback HTTP and port persistence");
    }
}
