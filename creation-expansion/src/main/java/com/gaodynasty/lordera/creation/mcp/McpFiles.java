package com.gaodynasty.lordera.creation.mcp;

import com.gaodynasty.gdynworld.api.script.ScriptImport;
import com.gaodynasty.gdynworld.api.script.ScriptValidation;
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
    static final List<String> ROOTS = List.of("server_scripts", "client_scripts", "shaders", "assets", "lang", "vfx");
    private static final int READ_LIMIT = 512 * 1024;
    private static final int LIST_LIMIT = 500;
    private static final Set<String> BINARY_EXTS = Set.of(
            "jar", "zip", "gz", "tar", "7z", "rar",
            "png", "jpg", "jpeg", "webp", "bmp", "ico",
            "ogg", "wav", "mp3", "glb", "gltf", "bin",
            "dat", "dat_old", "mca", "mcc", "nbt", "class", "dll", "so", "exe"
    );
    private final Path game;

    McpFiles(Path game) { this.game = game.toAbsolutePath().normalize(); }

    static int number(JsonObject args, String key, int fallback, int min, int max) {
        if (!present(args,key)) return fallback;
        require(args.get(key) instanceof JsonPrimitive n && n.isNumber());
        int value = args.get(key).getAsBigDecimal().intValueExact();
        require(value >= min && value <= max);
        return value;
    }

    static boolean present(JsonObject args, String key) {
        return args != null && args.has(key) && !args.get(key).isJsonNull();
    }

    static String string(JsonObject args, String key) {
        if (args != null && args.get(key) instanceof JsonPrimitive v && v.isString()) return v.getAsString();
        throw new IllegalArgumentException();
    }

    static String optionalString(JsonObject args, String key, String fallback) {
        return present(args, key) ? string(args, key) : fallback;
    }

    static boolean optionalBoolean(JsonObject args, String key, boolean fallback) {
        if (!present(args, key)) return fallback;
        if (args.get(key) instanceof JsonPrimitive v && v.isBoolean()) return v.getAsBoolean();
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
                require(Set.of("png","mcmeta","json","obj","mtl","glb","ogg").contains(suffix));
                yield ScriptImport.Root.ASSETS;
            }
            case "lang" -> {
                String leaf = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
                require(leaf.matches("[a-z0-9_.-]+\\.json"));
                yield ScriptImport.Root.LANG;
            }
            case "vfx" -> { require(suffix.equals("json")); yield ScriptImport.Root.VFX; }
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

    private Path resolveInGame(String rel) throws IOException {
        String clean = rel == null ? "" : rel.replace('\\', '/').strip();
        while (clean.startsWith("/")) clean = clean.substring(1);
        while (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        require(clean.length() <= 320 && !clean.contains("..") && !clean.contains(":"));
        Path p = clean.isEmpty() ? game : game.resolve(clean).normalize();
        return checked(p);
    }

    JsonObject listDir(JsonObject args) throws IOException {
        String rel = optionalString(args, "path", "");
        int maxDepth = number(args,"depth",2,1,5);
        int limit = number(args,"limit",100,1,LIST_LIMIT);
        int offset = number(args,"offset",0,0,Integer.MAX_VALUE);
        int matches = 0;
        String filter = optionalString(args, "filter", "").toLowerCase(Locale.ROOT);
        require(filter.length() <= 128);
        Path base = resolveInGame(rel);
        require(Files.isDirectory(base, NOFOLLOW_LINKS));
        var entries = new JsonArray();
        boolean truncated = false;
        try (Stream<Path> walk = Files.walk(base, maxDepth)) {
            var iter = walk.iterator();
            while (iter.hasNext()) {
                Path p = iter.next();
                if (p.equals(base)) continue;
                String path = game.relativize(p).toString().replace('\\', '/');
                if (!filter.isEmpty() && !path.toLowerCase(Locale.ROOT).contains(filter)) continue;
                // Files.walk does not follow links. Resolve again when actually opening a file.
                if (Files.isSymbolicLink(p) || matches++ < offset) continue;
                if (entries.size() >= limit) {
                    truncated = true;
                    break;
                }
                boolean isDir = Files.isDirectory(p, NOFOLLOW_LINKS);
                var row = new JsonObject();
                row.addProperty("path", path);
                row.addProperty("type", isDir ? "dir" : "file");
                if (!isDir) row.addProperty("size", Files.size(p));
                entries.add(row);
            }
        }
        var out = new JsonObject();
        out.addProperty("gameDir", game.toString());
        out.addProperty("base", rel);
        out.addProperty("truncated", truncated);
        if (truncated) out.addProperty("nextOffset", offset + entries.size());
        out.add("entries", entries);
        return out;
    }

    String readGameFile(JsonObject args) throws IOException {
        String rel = string(args, "path");
        require(!rel.isBlank());
        Path file = resolveInGame(rel);
        require(Files.isRegularFile(file, NOFOLLOW_LINKS));
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && BINARY_EXTS.contains(name.substring(dot + 1))) {
            throw new IllegalArgumentException();
        }
        try (var in = Files.newInputStream(file, NOFOLLOW_LINKS)) {
            byte[] bytes = in.readNBytes(READ_LIMIT + 1);
            if (bytes.length > READ_LIMIT) throw new McpTools.Failure("size");
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    JsonArray readMany(JsonObject args, McpConfig config) {
        var requests = args.getAsJsonArray("paths");
        require(requests != null && !requests.isEmpty() && requests.size() <= 16);
        var rows = new JsonArray();
        int budget = READ_LIMIT;
        for (var item : requests) {
            require(item instanceof JsonPrimitive p && p.isString());
            var row = new JsonObject();
            row.addProperty("path", item.getAsString());
            try {
                if (budget <= 0) throw new McpTools.Failure("size");
                String text = readGameFile(row);
                int bytes = text.getBytes(StandardCharsets.UTF_8).length;
                if (bytes > budget) throw new McpTools.Failure("size");
                budget -= bytes;
                row.addProperty("content",config.redact(text));
            } catch (McpTools.Failure e) {
                row.addProperty("error",e.key);
            } catch (IOException | IllegalArgumentException e) {
                row.addProperty("error","file");
            }
            rows.add(row);
        }
        return rows;
    }

    JsonArray listPacks(boolean countFiles) throws IOException {
        var out = new JsonArray();
        Path packsRoot = checked(game.resolve("gdynworld").resolve("packs"));
        if (!Files.isDirectory(packsRoot, NOFOLLOW_LINKS)) return out;
        try (Stream<Path> dirs = Files.list(packsRoot)) {
            for (Path dir : dirs.sorted().toList()) {
                if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) continue;
                String id = dir.getFileName().toString();
                if (id.startsWith(".")) continue;
                var row = new JsonObject();
                row.addProperty("id", id);
                Path meta = dir.resolve("pack.json");
                if (Files.isRegularFile(meta, NOFOLLOW_LINKS) && Files.size(meta) <= READ_LIMIT) {
                    try {
                        var obj = JsonParser.parseString(Files.readString(meta, StandardCharsets.UTF_8)).getAsJsonObject();
                        if (obj.has("name")) row.add("name", obj.get("name"));
                        if (obj.has("version")) row.add("version", obj.get("version"));
                        if (obj.has("depends")) row.add("depends", obj.get("depends"));
                    } catch (Exception ignored) {}
                }
                if (!countFiles) { out.add(row); continue; }
                var counts = new JsonObject();
                for (String root : ROOTS) {
                    Path sub = dir.resolve(root);
                    if (!Files.isDirectory(sub, NOFOLLOW_LINKS)) continue;
                    try (Stream<Path> walk = Files.walk(sub)) {
                        long n = walk.filter(p -> Files.isRegularFile(p, NOFOLLOW_LINKS)).count();
                        if (n > 0) counts.addProperty(root, n);
                    }
                }
                row.add("files", counts);
                out.add(row);
            }
        }
        return out;
    }

    JsonArray list(JsonObject args) throws IOException {
        String filter = optionalString(args, "root", null);
        String packFilter = optionalString(args, "pack", null);
        require(filter == null || ROOTS.contains(filter));
        require(packFilter == null || (!packFilter.isBlank() && !packFilter.contains("..") && !packFilter.contains("/") && !packFilter.contains("\\")));
        var rows = new JsonArray();
        // 1. 分包目录：gdynworld/packs/<pack>/<root>/...
        Path packsRoot = checked(game.resolve("gdynworld").resolve("packs"));
        if (Files.isDirectory(packsRoot, NOFOLLOW_LINKS)) {
            try (Stream<Path> dirs = Files.list(packsRoot)) {
                for (Path packDir : dirs.sorted().toList()) {
                    if (!Files.isDirectory(packDir, NOFOLLOW_LINKS)) continue;
                    String packId = packDir.getFileName().toString();
                    if (packId.startsWith(".")) continue;
                    if (packFilter != null && !packFilter.equals(packId)) continue;
                    for (String root : ROOTS) {
                        if (filter != null && !filter.equals(root)) continue;
                        scanDir(rows, packId, root, checked(packDir.resolve(root)));
                    }
                }
            }
        }
        // 2. 兼容旧目录：gdynworld/<root>/...
        if (packFilter == null) {
            for (String root : ROOTS) {
                if (filter != null && !filter.equals(root)) continue;
                scanDir(rows, null, root, checked(game.resolve("gdynworld").resolve(root)));
            }
        }
        return rows;
    }

    private void scanDir(JsonArray rows, String packId, String root, Path base) throws IOException {
        if (!Files.isDirectory(base, NOFOLLOW_LINKS)) return;
        try (Stream<Path> walk = Files.walk(base)) {
            var iter = walk.iterator();
            while (iter.hasNext()) {
                Path p = iter.next();
                if (!Files.isRegularFile(p, NOFOLLOW_LINKS)) continue;
                String rel = base.relativize(p).toString().replace('\\','/');
                try { kind(root, rel); checked(p); }
                catch (IllegalArgumentException ignored) { continue; }
                var entry = new JsonObject();
                if (packId != null) entry.addProperty("pack", packId);
                entry.addProperty("root", root);
                entry.addProperty("path", packId != null ? packId + "/" + rel : rel);
                entry.addProperty("size", Files.size(p));
                rows.add(entry);
            }
        }
    }

    String read(JsonObject args) throws IOException {
        String root = string(args,"root"), path = string(args,"path");
        String pack = optionalString(args,"pack", null);
        if (pack != null && !path.startsWith(pack + "/")) path = pack + "/" + path;
        kind(root, path);
        require(!path.endsWith(".png") && !path.endsWith(".ogg") && !path.endsWith(".wav") && !path.endsWith(".glb"));
        Path file = null;
        int slash = path.indexOf('/');
        if (slash > 0) {
            String candidatePack = path.substring(0, slash);
            String rel = path.substring(slash + 1);
            Path packFile = checked(game.resolve("gdynworld").resolve("packs").resolve(candidatePack).resolve(root).resolve(rel));
            if (Files.isRegularFile(packFile, NOFOLLOW_LINKS)) file = packFile;
        }
        if (file == null) {
            file = checked(game.resolve("gdynworld").resolve(root).resolve(path));
        }
        require(Files.isRegularFile(file, NOFOLLOW_LINKS));
        try (var in = Files.newInputStream(file, NOFOLLOW_LINKS)) {
            byte[] bytes = in.readNBytes(READ_LIMIT + 1);
            if (bytes.length > READ_LIMIT) throw new McpTools.Failure("size");
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    /** 只检查脚本，不写文件、不重载。路径是 {@code 包/server_scripts|client_scripts|tests/相对路径.java}，没给 text 就查磁盘上的。 */
    JsonObject check(JsonObject args) throws IOException {
        var files = args.getAsJsonArray("files");
        require(files != null && !files.isEmpty() && files.size() <= 128);
        var sources = new LinkedHashMap<String, String>();
        for (var item : files) {
            var f = item.getAsJsonObject();
            String path = string(f,"path"), text = optionalString(f,"text",null);
            String[] part = path.split("/",3);
            require(part.length == 3 && path.endsWith(".java"));
            kind(part[1].equals("tests") ? "server_scripts" : part[1], part[0] + "/" + part[2]);
            Path file = checked(game.resolve("gdynworld").resolve("packs").resolve(path));
            long size = text != null ? text.getBytes(StandardCharsets.UTF_8).length : Files.isRegularFile(file, NOFOLLOW_LINKS) ? Files.size(file) : 0;
            if (size > READ_LIMIT) throw new McpTools.Failure("size");
            sources.put(path, text);
        }
        return ScriptValidation.check(sources).json();
    }

    static List<ScriptImport.Entry> entries(JsonObject args) {
        var files = args.getAsJsonArray("files");
        require(files != null && files.size() > 0 && files.size() <= 128);
        var result = new ArrayList<ScriptImport.Entry>();
        for (var item : files) {
            var f = item.getAsJsonObject();
            String root = string(f,"root"), path = string(f,"path");
            if (present(f, "pack")) {
                String pack = string(f, "pack");
                require(!pack.isBlank() && !pack.contains("/") && !pack.contains("\\") && !pack.contains(".."));
                if (!path.startsWith(pack + "/")) path = pack + "/" + path;
            }
            var kind = kind(root, path);
            if (kind == ScriptImport.Root.LANG && root.equals("server_scripts") && path.startsWith("lang/")) {
                path = path.substring(5);
            }
            boolean delete = optionalBoolean(f, "delete", false);
            byte[] data = null;
            if (!delete) {
                String content = string(f,"content");
                if (path.endsWith(".png") || path.endsWith(".ogg") || path.endsWith(".wav") || path.endsWith(".glb")) {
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
        if (present(args, "lines")) {
            require(args.get("lines") instanceof JsonPrimitive n && n.isNumber());
            lines = Math.clamp(args.get("lines").getAsBigDecimal().intValueExact(), 1, 300);
        }
        String filter = optionalString(args,"filter", "").toLowerCase(Locale.ROOT);
        require(filter.length() <= 256);
        Path log = checked(game.resolve("logs/latest.log"));
        boolean digest = optionalBoolean(args, "digest", false);
        var kinds = new java.util.LinkedHashMap<String, String[]>();
        var counts = new java.util.HashMap<String, Integer>();
        var tail = new ArrayDeque<String>();
        try (FileChannel channel = FileChannel.open(log, StandardOpenOption.READ, NOFOLLOW_LINKS)) {
            long start = Math.max(0, channel.size() - 2L * 1024 * 1024);
            channel.position(Math.max(0,start-1));
            boolean partial = start > 0 && java.nio.channels.Channels.newInputStream(channel).read() != '\n';
            // A concurrent append cannot extend this snapshot. The first byte may split a UTF-8 character.
            byte[] bytes = java.nio.channels.Channels.newInputStream(channel).readNBytes(2 * 1024 * 1024);
            var input = new java.io.BufferedReader(new java.io.StringReader(new String(bytes,StandardCharsets.UTF_8)));
            if (partial) input.readLine();
            String[] current = null;
            for (String line; (line = input.readLine()) != null;) {
                if (!filter.isEmpty() && !line.toLowerCase(Locale.ROOT).contains(filter)) continue;
                if (digest) {
                    // 只留警告和报错，数字不同的算同一种，后面跟的那几行（异常、出处）带着第一处的
                    boolean head = line.matches("\\[.*?].*");
                    if (head && !line.contains("/WARN]") && !line.contains("/ERROR]") && !line.contains("/FATAL]")) current = null;
                    else if (head) {
                        String kind = line.replaceFirst("^\\[[^]]*]\\s*", "").replaceAll("[0-9a-f]{8}-[0-9a-f-]{27}|\\d+", "#");
                        current = counts.merge(kind, 1, Integer::sum) == 1 ? new String[]{line, "0"} : null;
                        if (current != null) kinds.put(kind, current);
                    } else if (current != null && Integer.parseInt(current[1]) < 6) {
                        current[0] += "\n" + line;
                        current[1] = String.valueOf(Integer.parseInt(current[1]) + 1);
                    }
                    continue;
                }
                if (tail.size() == lines) tail.removeFirst();
                tail.addLast(line);
            }
        }
        if (digest) return kinds.entrySet().stream().sorted(java.util.Comparator.comparingInt(e -> -counts.get(e.getKey()))).limit(lines)
                .map(e -> "x" + counts.get(e.getKey()) + "  " + e.getValue()[0]).toList();
        return List.copyOf(tail);
    }
}
