package com.gaodynasty.lordera.creation.mcp;

import com.google.gson.*;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.gaodynasty.lordera.creation.mcp.McpBridge.Operation;
import static com.gaodynasty.lordera.creation.mcp.McpText.tr;

final class McpTools {
    static final class Failure extends RuntimeException {
        final String key;
        Failure(String key) { this.key = key; }
    }

    private final McpConfig config;
    private final McpFiles files;
    private final McpTransfers transfers = new McpTransfers();

    McpTools(McpConfig config, Path game) {
        this.config = config;
        files = new McpFiles(game);
    }

    JsonObject list() {
        var tools = new JsonArray();
        var root = property("string");
        root.add("enum", McpConfig.JSON.toJsonTree(McpFiles.ROOTS));
        var pack = property("string");
        var path = property("string");
        var entry = schema("pack",pack,"root",root,"path",path,"content",property("string"),"delete",property("boolean"));
        require(entry,"root","path");
        var batch = property("array");
        batch.add("items",entry);
        batch.addProperty("minItems",1);
        batch.addProperty("maxItems",128);
        var lines = property("integer");
        lines.addProperty("default",80);
        lines.addProperty("minimum",1);
        lines.addProperty("maximum",300);
        var depth = property("integer");
        depth.addProperty("default",2);
        depth.addProperty("minimum",1);
        depth.addProperty("maximum",5);
        add(tools,"status",schema());
        var limit = property("integer");
        limit.addProperty("minimum",1);
        limit.addProperty("maximum",500);
        limit.addProperty("default",100);
        add(tools,"list_dir",schema("path",path,"depth",depth,"filter",property("string"),
                "limit",limit,"offset",property("integer")));
        var paths = property("array");
        paths.add("items",path);
        paths.addProperty("minItems",1);
        paths.addProperty("maxItems",16);
        add(tools,"read_files",schema("paths",paths),"paths");
        add(tools,"read_file",schema("path",path),"path");
        add(tools,"list_packs",schema("counts",property("boolean")));
        add(tools,"list_scripts",schema("pack",pack,"root",root));
        add(tools,"read_script",schema("pack",pack,"root",root,"path",path),"root","path");
        add(tools,"import_files",schema("files",batch),"files");
        var source = schema("path",path,"text",property("string"));
        require(source,"path");
        var sources = property("array");
        sources.add("items",source);
        sources.addProperty("minItems",1);
        sources.addProperty("maxItems",128);
        add(tools,"check_script",schema("files",sources),"files");
        var wait = property("integer");
        wait.addProperty("minimum",0);
        wait.addProperty("maximum",5000);
        wait.addProperty("default",250);
        add(tools,"sync_push",schema("pack",pack,"delete",property("boolean"),"waitMs",wait),"pack");
        add(tools,"sync_pull",schema("force",property("boolean"),"prefix",property("string"),"waitMs",wait));
        add(tools,"sync_rollback",schema("revision",property("integer"),"waitMs",wait),"revision");
        add(tools,"sync_result",schema("job",property("string"),"waitMs",wait),"job");
        add(tools,"check_errors",schema());
        add(tools,"list_slots",schema());
        add(tools,"recent_logs",schema("lines",lines,"filter",property("string"),"digest",property("boolean")));
        add(tools,"run_command",schema("command",property("string")),"command");
        var ticks = property("integer");
        ticks.addProperty("minimum",1);
        ticks.addProperty("maximum",200);
        ticks.addProperty("default",60);
        var times = property("integer");
        times.addProperty("minimum",1);
        times.addProperty("maximum",50);
        add(tools,"screenshot",schema("mark",property("boolean")));
        var side=property("string");
        side.add("enum",McpConfig.JSON.toJsonTree(List.of("client","server")));
        add(tools,"runtime",schema("side",side,"limit",limit));
        add(tools,"symbols",schema("side",side,"query",property("string"),"limit",limit),"query");
        add(tools,"reload_preview",schema("side",side,"source",property("string"),"limit",limit),"source");
        add(tools,"inspect",schema("id",property("string")));
        add(tools,"trace",schema("id",property("string"),"ticks",ticks));
        var seconds = property("integer");
        seconds.addProperty("minimum",1);
        seconds.addProperty("maximum",McpProfile.LONGEST);
        seconds.addProperty("default",10);
        add(tools,"profile",schema("seconds",seconds));
        add(tools,"test",schema("filter",property("string"),"changed",property("boolean"),"view",property("boolean"),
                "verbose",property("boolean"),"times",times,"job",property("string")));
        var out = new JsonObject();
        out.add("tools",tools);
        return out;
    }

    private static JsonObject property(String type) {
        var property = new JsonObject();
        property.addProperty("type",type);
        return property;
    }

    private static JsonObject schema(Object... pairs) {
        var schema = property("object");
        var props = new JsonObject();
        for (int i=0; i<pairs.length; i+=2) props.add((String)pairs[i],(JsonObject)pairs[i+1]);
        schema.add("properties",props);
        schema.addProperty("additionalProperties",false);
        return schema;
    }

    private static void require(JsonObject schema,String... fields) {
        if (fields.length > 0) schema.add("required",McpConfig.JSON.toJsonTree(fields));
    }

    private static void add(JsonArray tools,String name,JsonObject schema,String... required) {
        var tool = new JsonObject();
        tool.addProperty("name","lordera_" + name);
        tool.addProperty("description",tr("tool." + name));
        require(schema,required);
        tool.add("inputSchema",schema);
        tools.add(tool);
    }

    JsonObject call(JsonObject params, AtomicBoolean active) {
        String name = McpFiles.string(params,"name");
        var a = McpFiles.present(params,"arguments") ? params.getAsJsonObject("arguments") : new JsonObject();
        try {
            if (name.equals("lordera_screenshot")) {
                var shot = McpDebug.screenshot(McpFiles.optionalBoolean(a,"mark",false));
                var result = result(shot.text() == null ? "" : config.redact(shot.text()),false);
                var image = new JsonObject();
                image.addProperty("type","image");
                image.addProperty("data",java.util.Base64.getEncoder().encodeToString(shot.png()));
                image.addProperty("mimeType","image/png");
                var content = result.getAsJsonArray("content");
                if (shot.text() == null) content.remove(0);
                content.add(image);
                return result;
            }
            String text = switch (name) {
                case "lordera_runtime", "lordera_symbols", "lordera_reload_preview" -> McpDebug.diagnostics(name,a);
                case "lordera_inspect" -> McpDebug.inspect(McpFiles.present(a,"id") ? McpFiles.string(a,"id") : "");
                case "lordera_trace" -> McpDebug.trace(McpFiles.present(a,"id") ? McpFiles.string(a,"id") : "",
                        McpFiles.present(a,"ticks") ? a.get("ticks").getAsInt() : 60);
                case "lordera_profile" -> McpProfile.run(a);
                case "lordera_test" -> McpDebug.test(a);
                case "lordera_status", "lordera_check_errors" -> McpGame.invoke(config,active,Operation.STATUS,List.of(),null);
                case "lordera_list_dir" -> files.listDir(a).toString();
                case "lordera_read_file" -> files.readGameFile(a);
                case "lordera_read_files" -> files.readMany(a, config).toString();
                case "lordera_list_packs" -> files.listPacks(McpFiles.optionalBoolean(a,"counts",false)).toString();
                case "lordera_list_scripts" -> files.list(a).toString();
                case "lordera_read_script" -> files.read(a);
                case "lordera_check_script" -> files.check(a).toString();
                case "lordera_import_files" -> McpGame.invoke(config,active,Operation.IMPORT,McpFiles.entries(a),null);
                case "lordera_sync_push", "lordera_sync_pull", "lordera_sync_rollback", "lordera_sync_result" ->
                        transfers.call(name,a,active);
                case "lordera_list_slots" -> McpGame.invoke(config,active,Operation.SLOTS,List.of(),null);
                case "lordera_recent_logs" -> String.join("\n",files.logs(a));
                case "lordera_run_command" -> {
                    if (!config.allowRunCommand) throw new Failure("disabled");
                    String command = McpFiles.string(a,"command").strip();
                    if (command.isEmpty() || command.length()>32767 || command.chars().anyMatch(Character::isISOControl))
                        throw new Failure("params");
                    yield McpGame.invoke(config,active,null,List.of(),command);
                }
                default -> throw new Failure("tool");
            };
            boolean failed = false;
            if (name.equals("lordera_import_files") || name.equals("lordera_check_script") || name.startsWith("lordera_sync_") || name.equals("lordera_test")) {
                var response = JsonParser.parseString(text).getAsJsonObject();
                failed = response.has("ok") && !response.get("ok").getAsBoolean();
            }
            return result((name.equals("lordera_read_script") || name.equals("lordera_read_files")) ? config.hideTokens(text) : config.redact(text),failed);
        } catch (Exception e) {
            Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
            String key = cause instanceof Failure f ? f.key : cause instanceof TimeoutException ? "timeout"
                    : cause instanceof java.io.IOException ? "file" : cause instanceof RuntimeException ? "params" : "failed";
            return result(tr("error." + key),true);
        }
    }

    private static JsonObject result(String text, boolean error) {
        var part = new JsonObject();
        part.addProperty("type","text");
        part.addProperty("text",text);
        var content = new JsonArray();
        content.add(part);
        var result = new JsonObject();
        result.add("content",content);
        result.addProperty("isError",error);
        return result;
    }
}
