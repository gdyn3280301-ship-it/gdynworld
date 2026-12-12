package com.gaodynasty.lordera.creation.mcp;

import com.gaodynasty.gdynworld.api.script.ScriptImport;
import com.google.gson.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

final class McpFiles {
    static final List<String> ROOTS = List.of("server_scripts", "client_scripts", "shaders", "assets");
    private static final int READ_LIMIT = 512 * 1024;
    private final Path game;

    McpFiles(Path game) { this.game = game.toAbsolutePath().normalize(); }

    static String string(JsonObject args, String key) {
        if (args.get(key) instanceof JsonPrimitive v && v.isString()) return v.getAsString();
        throw new IllegalArgumentException();
    }

    private static void require(boolean ok) {
        if (!ok) throw new IllegalArgumentException();
    }

    private static ScriptImport.Root kind(String root, String path) {
        require(ROOTS.contains(root) && path.length() <= 240 && !path.contains("..")
                && !path.contains("\\") && !path.contains(":"));
        for (String part : path.split("/", -1)) {
            require(!part.isBlank() && !part.startsWith(".") && !part.endsWith(".") && !part.endsWith(" ")
                    && !part.equalsIgnoreCase("build") && !part.equalsIgnoreCase("out")
                    && !part.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])([.].*)?")
                    && part.chars().noneMatch(Character::isISOControl));
        }
        String suffix = path.substring(path.lastIndexOf('.') + 1);
        require(path.contains("."));
        return switch (root) {
            case "server_scripts" -> {
                if (path.startsWith("lang/")) {
                    require(path.matches("lang/[a-z0-9_.-]+\\.json"));
                    yield ScriptImport.Root.LANG;
                }
                require(suffix.equals("java") && !path.regionMatches(true,0,"lang/",0,5));
                yield ScriptImport.Root.SCRIPTS;
            }
            case "client_scripts" -> { require(suffix.equals("java")); yield ScriptImport.Root.CLIENT_SCRIPTS; }
            case "shaders" -> {
                require(Set.of("fsh","vsh","glsl","json").contains(suffix));
                yield ScriptImport.Root.SHADERS;
            }
            case "assets" -> {
                require(Set.of("png","mcmeta","json","obj","mtl","ogg").contains(suffix));
                yield ScriptImport.Root.ASSETS;
            }
            default -> throw new IllegalArgumentException();
        };
    }

    private Path checked(Path path) throws IOException {
        require(path.startsWith(game));
        Path part = game;
        for (Path name : game.relativize(path)) {
            part = part.resolve(name);
            if (Files.exists(part, NOFOLLOW_LINKS))
                require(!Files.isSymbolicLink(part) && part.toRealPath().equals(part));
        }
        return path;
    }

    JsonArray list(JsonObject args) throws IOException {
        String filter = args.has("root") ? string(args, "root") : null;
        require(filter == null || ROOTS.contains(filter));
        var rows = new JsonArray();
        for (String root : ROOTS) {
            if (filter != null && !filter.equals(root)) continue;
            Path base = checked(game.resolve("gdynworld").resolve(root));
            if (!Files.isDirectory(base, NOFOLLOW_LINKS)) continue;
            try (Stream<Path> walk = Files.walk(base)) {
                var iter = walk.iterator();
                while (iter.hasNext()) {
                    Path p = iter.next();
                    if (!Files.isRegularFile(p, NOFOLLOW_LINKS)) continue;
                    String path = base.relativize(p).toString().replace('\\','/');
                    try { kind(root, path); checked(p); }
                    catch (IllegalArgumentException ignored) { continue; }
                    var entry = new JsonObject();
                    entry.addProperty("root", root);
                    entry.addProperty("path", path);
                    entry.addProperty("size", Files.size(p));
                    rows.add(entry);
                }
            }
        }
        return rows;
    }

    String read(JsonObject args) throws IOException {
        String root = string(args,"root"), path = string(args,"path");
        kind(root, path);
        require(!path.endsWith(".png") && !path.endsWith(".ogg"));
        Path file = checked(game.resolve("gdynworld").resolve(root).resolve(path));
        require(Files.isRegularFile(file, NOFOLLOW_LINKS));
        try (var in = Files.newInputStream(file, NOFOLLOW_LINKS)) {
            byte[] bytes = in.readNBytes(READ_LIMIT + 1);
            if (bytes.length > READ_LIMIT) throw new McpTools.Failure("size");
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    static List<ScriptImport.Entry> entries(JsonObject args) {
        var files = args.getAsJsonArray("files");
        require(files != null && files.size() > 0 && files.size() <= 128);
        var result = new ArrayList<ScriptImport.Entry>();
        for (var item : files) {
            var f = item.getAsJsonObject();
            String root = string(f,"root"), path = string(f,"path");
            var kind = kind(root, path);
            if (kind == ScriptImport.Root.LANG) path = path.substring(5);
            require(!f.has("delete") || f.get("delete") instanceof JsonPrimitive v && v.isBoolean());
            boolean delete = f.has("delete") && f.get("delete").getAsBoolean();
            byte[] data = null;
            if (!delete) {
                String content = string(f,"content");
                if (path.endsWith(".png") || path.endsWith(".ogg")) {
                    require(content.startsWith("base64:"));
                    data = Base64.getDecoder().decode(content.substring(7));
                } else data = content.getBytes(StandardCharsets.UTF_8);
            }
            result.add(new ScriptImport.Entry(kind,path,data));
        }
        return List.copyOf(result);
    }

    List<String> logs(JsonObject args) throws IOException {
        int lines = 80;
        if (args.has("lines")) {
            require(args.get("lines") instanceof JsonPrimitive n && n.isNumber());
            lines = Math.clamp(args.get("lines").getAsBigDecimal().intValueExact(), 1, 300);
        }
        String filter = args.has("filter") ? string(args,"filter").toLowerCase(Locale.ROOT) : "";
        require(filter.length() <= 256);
        Path log = checked(game.resolve("logs/latest.log"));
        var tail = new ArrayDeque<String>();
        try (FileChannel channel = FileChannel.open(log, StandardOpenOption.READ, NOFOLLOW_LINKS)) {
            long start = Math.max(0, channel.size() - 2L * 1024 * 1024);
            channel.position(Math.max(0,start-1));
            boolean partial = start > 0 && java.nio.channels.Channels.newInputStream(channel).read() != '\n';
            // A concurrent append cannot extend this snapshot. The first byte may split a UTF-8 character.
            byte[] bytes = java.nio.channels.Channels.newInputStream(channel).readNBytes(2 * 1024 * 1024);
            var input = new java.io.BufferedReader(new java.io.StringReader(new String(bytes,StandardCharsets.UTF_8)));
            if (partial) input.readLine();
            for (String line; (line = input.readLine()) != null;) {
                if (!filter.isEmpty() && !line.toLowerCase(Locale.ROOT).contains(filter)) continue;
                if (tail.size() == lines) tail.removeFirst();
                tail.addLast(line);
            }
        }
        return List.copyOf(tail);
    }
}
