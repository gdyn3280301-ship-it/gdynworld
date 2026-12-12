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

    McpTools(McpConfig config, Path game) {
        this.config = config;
        files = new McpFiles(game);
    }

    JsonObject list() {
        var tools = new JsonArray();
        var root = property("string");
        root.add("enum", McpConfig.JSON.toJsonTree(McpFiles.ROOTS));
        var path = property("string");
        var entry = schema("root",root,"path",path,"content",property("string"),"delete",property("boolean"));
        require(entry,"root","path");
        var batch = property("array");
        batch.add("items",entry);
        batch.addProperty("minItems",1);
        batch.addProperty("maxItems",128);
        var lines = property("integer");
        lines.addProperty("default",80);
        lines.addProperty("minimum",1);
        lines.addProperty("maximum",300);
        add(tools,"status",schema());
        add(tools,"list_scripts",schema("root",root));
        add(tools,"read_script",schema("root",root,"path",path),"root","path");
        add(tools,"import_files",schema("files",batch),"files");
        add(tools,"list_slots",schema());
        add(tools,"recent_logs",schema("lines",lines,"filter",property("string")));
        add(tools,"run_command",schema("command",property("string")),"command");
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
        var a = params.has("arguments") ? params.getAsJsonObject("arguments") : new JsonObject();
        try {
            String text = switch (name) {
                case "lordera_status" -> McpGame.invoke(config,active,Operation.STATUS,List.of(),null);
                case "lordera_list_scripts" -> files.list(a).toString();
                case "lordera_read_script" -> files.read(a);
                case "lordera_import_files" -> McpGame.invoke(config,active,Operation.IMPORT,McpFiles.entries(a),null);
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
            boolean failed = name.equals("lordera_import_files") && !JsonParser.parseString(text).getAsJsonObject().get("ok").getAsBoolean();
            return result(name.equals("lordera_read_script") ? config.hideTokens(text) : config.redact(text),failed);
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
