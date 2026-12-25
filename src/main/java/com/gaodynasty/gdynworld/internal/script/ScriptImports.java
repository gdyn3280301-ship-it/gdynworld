package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.ScriptImport.Entry;
import com.gaodynasty.gdynworld.api.script.ScriptImport.Result;
import com.gaodynasty.gdynworld.api.script.ScriptImport.Root;
import com.gaodynasty.gdynworld.internal.asset.AssetSync;
import com.gaodynasty.gdynworld.internal.fx.ShaderSync;
import com.mojang.logging.LogUtils;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.NoSuchFileException;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

public final class ScriptImports {
    static final int TEXT_LIMIT = 512 * 1024;
    private static final int BATCH_LIMIT = 16 * 1024 * 1024;
    private static final int MAX_ENTRIES = 128;
    private static final Gson JSON = new Gson();
    private static final Map<Root, Set<String>> SUFFIXES = Map.of(
            Root.SCRIPTS, Set.of(".java"), Root.CLIENT_SCRIPTS, Set.of(".java"),
            Root.SHADERS, Set.of(".fsh", ".vsh", ".glsl", ".json"),
            Root.ASSETS, Set.of(".png", ".mcmeta", ".json", ".obj", ".mtl", ".glb", ".ogg", ".wav"), Root.LANG, Set.of(".json"), Root.VFX, Set.of(".json"));

    private static boolean importing;

    private ScriptImports() {}

    private record Change(Root root, Path path, @Nullable byte[] content) {}
    private record Backup(Change change, @Nullable byte[] content) {}

    // Server-thread queue. Snapshot the next generation only after its predecessor commits.
    private static final java.util.Map<MinecraftServer,java.util.ArrayDeque<Runnable>> QUEUES =
            new java.util.IdentityHashMap<>();

    static void stopped(MinecraftServer server) { QUEUES.remove(server); }

    public static void prepare(MinecraftServer server,List<Entry> entries,Runnable commit) {
        if (!server.isSameThread()) throw new IllegalStateException("Expected server thread");
        var edits=new java.util.HashMap<String,String>();
        for (Entry entry:entries) if (entry.root()==Root.SCRIPTS && entry.path().endsWith(".java"))
            edits.put(entry.path(),entry.content()==null ? null : new String(entry.content(),java.nio.charset.StandardCharsets.UTF_8));
        var queue=QUEUES.computeIfAbsent(server,s->new java.util.ArrayDeque<>());
        if (queue.size()>=8) {
            if (entries.isEmpty()) return;
            throw new IllegalStateException("Script compile queue full");
        }
        queue.add(()->com.gaodynasty.gdynworld.internal.concurrent.Workers.background().execute(
                ScriptRuntime.library().prepare(com.gaodynasty.gdynworld.internal.pack.Packs.SERVER_SCRIPTS,edits,server,()->{
                    if (QUEUES.get(server)!=queue) return;
                    try {
                        if (server.isRunning()) commit.run();
                    } finally {
                        queue.remove();
                        if (queue.isEmpty()) QUEUES.remove(server);
                        else queue.element().run();
                    }
                })));
        if (queue.size()==1) queue.element().run();
    }

    public static Result apply(MinecraftServer server, List<Entry> entries) {
        return apply(server, entries, null);
    }

    public static Result apply(MinecraftServer server, List<Entry> entries,
                               @Nullable com.gaodynasty.gdynworld.api.script.ScriptImport.Commit commit) {
        if (!server.isSameThread() || !server.isRunning()) {
            return new Result(false, List.of("Import requires the running server thread"));
        }
        // 与启动预编译共用锁，避免它读到尚未提交的半批文件。
        synchronized (ScriptRuntime.class) {
            if (importing) return new Result(false, List.of("An import is already in progress"));
            importing = true;
            try {
                return applyLocked(server, entries, commit);
            } finally {
                importing = false;
            }
        }
    }

    private static Result applyLocked(MinecraftServer server, List<Entry> entries,
                                      @Nullable com.gaodynasty.gdynworld.api.script.ScriptImport.Commit commit) {
        if (entries.size() > MAX_ENTRIES) {
            return new Result(false, List.of("Too many files in one import (maximum " + MAX_ENTRIES + ")"));
        }
        var errors = new ArrayList<String>();
        var changes = new ArrayList<Change>();
        var targets = new HashSet<Path>();
        long size = 0;
        for (Entry entry : entries) {
            if (entry == null || entry.root() == null || entry.path() == null) {
                errors.add("Import entry requires a root and a path");
                continue;
            }
            try {
                byte[] data = entry.content();
                size += data == null ? 0 : data.length;
                if (size > BATCH_LIMIT) {
                    return new Result(false, List.of("Import exceeds " + BATCH_LIMIT + " bytes"));
                }
                Path path = target(entry.root(), entry.path(), data);
                if (!targets.add(path)) {
                    throw new IOException("Duplicate file in batch");
                }
                changes.add(new Change(entry.root(), path, data == null ? null : data.clone()));
            } catch (IOException | RuntimeException e) {
                errors.add(entry.root() + "/" + entry.path() + ": " + e.getMessage());
            }
        }
        if (!errors.isEmpty()) {
            return new Result(false, errors);
        }

        var backups = new ArrayList<Backup>();
        long saved = 0;
        for (Change change : changes) {
            try {
                Path path = change.path();
                if (Files.exists(path, NOFOLLOW_LINKS)) {
                    saved += Files.size(path);
                    if (saved > BATCH_LIMIT) {
                        throw new IOException("Original files exceed backup limit of " + BATCH_LIMIT + " bytes");
                    }
                    backups.add(new Backup(change, Files.readAllBytes(path)));
                } else {
                    backups.add(new Backup(change, null));
                }
            } catch (IOException | RuntimeException e) {
                return new Result(false, List.of(change.path() + ": " + e.getMessage()));
            }
        }
        EnumSet<Root> roots = EnumSet.noneOf(Root.class);
        changes.forEach(c -> roots.add(c.root()));
        boolean reload = roots.contains(Root.SCRIPTS) || roots.contains(Root.LANG);
        var previousLibrary=reload ? ScriptRuntime.library().fork() : null;
        int applied = 0;
        try {
            for (Change change : changes) {
                replace(change.path(), change.content());
                applied++;
            }
            if (reload) {
                Map<Path, List<String>> previous = ScriptRuntime.errors();
                ScriptRuntime.reload(server, diagnostics -> {
                    diagnostics.forEach((path, problems) -> {
                        Path key = path.isAbsolute() ? path : scriptPathOfDiagnostic(path);
                        if (targets.contains(key) || !problems.equals(previous.get(path))) {
                            problems.forEach(problem -> errors.add(path + ": " + problem));
                        }
                    });
                    return errors.isEmpty();
                });
            }
            if (errors.isEmpty()) {
                if (commit == null) {
                    sync(server, roots);
                } else {
                    commit.persist();
                    try {
                        sync(server, roots);
                    } catch (RuntimeException e) {
                        LogUtils.getLogger().error("Import committed but distribution failed. Reload required", e);
                        return new Result(true, List.of("Distribution failed after commit"));
                    }
                }
                return new Result(true, List.of());
            }
        } catch (IOException | RuntimeException e) {
            errors.add("Import failed: " + e.getMessage());
        }

        for (int i = applied - 1; i >= 0; i--) {
            Backup backup = backups.get(i);
            try {
                replace(backup.change().path(), backup.content());
            } catch (IOException | RuntimeException e) {
                errors.add("Rollback failed for " + backup.change().path() + ": " + e.getMessage());
                LogUtils.getLogger().error("Could not restore imported file {}", backup.change().path(), e);
            }
        }
        try {
            if (reload && applied > 0) {
                ScriptRuntime.library().restore(previousLibrary);
                ScriptRuntime.reload(server, diagnostics -> true);
            }
            if (applied > 0) {
                sync(server, roots);
            }
        } catch (RuntimeException e) {
            errors.add("Reload after rollback failed: " + e.getMessage());
        }
        return new Result(false, errors);
    }

    private static void sync(MinecraftServer server, Set<Root> roots) {
        // 混合提交和回滚都只在整批校验结束后分发一次。读和发在后台，放不下的要在这里就查出来，整批退回。
        if (roots.contains(Root.CLIENT_SCRIPTS)) ClientScriptSync.checkLimits();
        if (roots.contains(Root.CLIENT_SCRIPTS) || roots.contains(Root.SCRIPTS) || roots.contains(Root.LANG))
            ClientScriptSync.broadcast(server);
        if (roots.contains(Root.SHADERS)) ShaderSync.refresh();
        if (roots.contains(Root.ASSETS)) AssetSync.requestRefresh();
    }

    /** 编译诊断的键是「包ID/相对路径」：换成包里的真实文件。 */
    @Nullable
    private static Path scriptPathOfDiagnostic(Path key) {
        if (key.getNameCount() < 2) return null;
        var pack = com.gaodynasty.gdynworld.internal.pack.Packs.get(key.getName(0).toString());
        return pack == null ? null : pack.dir(com.gaodynasty.gdynworld.internal.pack.Packs.SERVER_SCRIPTS)
                .resolve(key.subpath(1, key.getNameCount()).toString()).toAbsolutePath().normalize();
    }

    private static String kindDir(Root root) {
        return switch (root) {
            case SCRIPTS -> com.gaodynasty.gdynworld.internal.pack.Packs.SERVER_SCRIPTS;
            case CLIENT_SCRIPTS -> com.gaodynasty.gdynworld.internal.pack.Packs.CLIENT_SCRIPTS;
            case SHADERS -> com.gaodynasty.gdynworld.internal.pack.Packs.SHADERS;
            case ASSETS -> com.gaodynasty.gdynworld.internal.pack.Packs.ASSETS;
            case LANG -> com.gaodynasty.gdynworld.internal.pack.Packs.LANG;
            case VFX -> com.gaodynasty.gdynworld.internal.pack.Packs.VFX;
        };
    }

    /** 包里这一种子目录：只能写文件夹形式的包，{@code local} 没有就建。 */
    private static Path root(Root kind, String packId) throws IOException {
        if (packId.equals(com.gaodynasty.gdynworld.internal.pack.Packs.LOCAL)) {
            return com.gaodynasty.gdynworld.internal.pack.Packs.writable(kindDir(kind)).toAbsolutePath().normalize();
        }
        var pack = com.gaodynasty.gdynworld.internal.pack.Packs.get(packId);
        if (pack == null) throw new IOException("No loaded script pack '" + packId + "'");
        if (pack.zipped()) throw new IOException("Script pack '" + packId + "' is a zip and read-only");
        return pack.dir(kindDir(kind)).toAbsolutePath().normalize();
    }

    private static Path target(Root kind, String name, @Nullable byte[] data) throws IOException {
        String full = name.replace('\\', '/');
        int slash = full.indexOf('/');
        if (slash <= 0) throw new IOException("Expected <pack id>/<path>");
        Path root = root(kind, full.substring(0, slash));
        String relative = full.substring(slash + 1);
        if (relative.length() > 240 || relative.isBlank() || relative.startsWith("/") || relative.indexOf(':') >= 0) {
            throw new IOException("Expected a relative file path");
        }
        for (String part : relative.split("/", -1)) {
            if (part.isEmpty() || part.startsWith(".") || part.endsWith(".") || part.endsWith(" ")
                    || part.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])([.].*)?")
                    || part.chars().anyMatch(c -> c < 32 || "<>\"|?*~".indexOf(c) >= 0)) {
                throw new IOException("Invalid path component: " + part);
            }
        }
        Path path = root.resolve(relative).normalize();
        if (!path.startsWith(root) || !SUFFIXES.get(kind).stream().anyMatch(relative::endsWith)) {
            throw new IOException("Path or extension is outside the allowlist");
        }
        if ((kind == Root.SCRIPTS || kind == Root.CLIENT_SCRIPTS) && ScriptFiles.isIgnored(root, path)
                || kind == Root.LANG && (path.getNameCount() != root.getNameCount() + 1
                        || !ResourceLocation.isValidPath(relative))
                || (kind == Root.ASSETS || kind == Root.SHADERS || kind == Root.VFX) && !ResourceLocation.isValidPath(relative)) {
            throw new IOException("File name cannot be loaded from this directory");
        }
        if (data != null) {
            int limit = kind == Root.ASSETS && relative.endsWith(".glb") ? AssetSync.MAX_GLB
                    : kind == Root.ASSETS && (relative.endsWith(".ogg") || relative.endsWith(".wav")) ? AssetSync.MAX_SOUND_BYTES
                    : kind == Root.ASSETS && relative.endsWith(".png") ? AssetSync.MAX_PNG : TEXT_LIMIT;
            if (data.length > limit) throw new IOException("File exceeds " + limit + " bytes");
            if (relative.endsWith(".png")) {
                validatePng(data);
            } else if (relative.endsWith(".glb")) {
                var header=ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                if (data.length<28 || header.getInt()!=0x46546c67 || header.getInt()!=2 || header.getInt()!=data.length)
                    throw new IOException("Invalid GLB 2.0 header");
            } else if (relative.endsWith(".ogg")) {
                validateOgg(data);
            } else if (relative.endsWith(".wav")) {
                if (data.length < 44 || ByteBuffer.wrap(data).getInt(0) != 0x52494646) throw new IOException("Invalid WAV audio header");
            } else {
                String source = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
                if (kind == Root.SHADERS && source.length() > ShaderSync.MAX_SOURCE) {
                    throw new IOException("Shader exceeds " + ShaderSync.MAX_SOURCE + " characters");
                }
                if (kind == Root.LANG) {
                    JsonReader reader = new JsonReader(new StringReader(source));
                    JsonElement json = JSON.getAdapter(JsonElement.class).read(reader);
                    if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Unexpected text after JSON object");
                    if (json == null || !json.isJsonObject() || json.getAsJsonObject().entrySet().stream()
                            .anyMatch(e -> !e.getValue().isJsonPrimitive() || !e.getValue().getAsJsonPrimitive().isString())) {
                        throw new IOException("Expected a JSON object with string translations");
                    }
                }
            }
        }
        verifyPath(path);
        return path;
    }

    private static void validatePng(byte[] data) throws IOException {
        if (!AssetSync.validPng(data)) {
            throw new IOException("Invalid or oversized PNG image");
        }
    }

    private static void validateOgg(byte[] data) throws IOException {
        if (data.length < 4 || ByteBuffer.wrap(data).getInt(0) != 0x4F676753) {
            throw new IOException("Invalid OGG audio header");
        }
    }

    /** 拒绝符号链接、Windows junction 和其他跳转；从游戏根路径的上层向下检查。 */
    private static void verifyPath(Path path) throws IOException {
        Path current = path.getRoot();
        for (Path part : path) {
            current = current.resolve(part);
            BasicFileAttributes attrs;
            try {
                attrs = Files.readAttributes(current, BasicFileAttributes.class, NOFOLLOW_LINKS);
            } catch (NoSuchFileException e) {
                return; // 尚不存在的后续目录由本批创建
            }
            if (attrs.isSymbolicLink() || attrs.isOther() || !current.toRealPath().equals(current)
                    || (current.equals(path) ? !attrs.isRegularFile() : !attrs.isDirectory())) {
                throw new IOException("Unsafe or unexpected file type: " + current);
            }
        }
    }

    private static void replace(Path path, @Nullable byte[] content) throws IOException {
        verifyPath(path);
        if (content == null) {
            Files.deleteIfExists(path);
            return;
        }
        Files.createDirectories(path.getParent());
        Path staged = Files.createTempFile(path.getParent(), ".lordera-import-", ".tmp");
        try {
            try (var channel = java.nio.channels.FileChannel.open(staged, java.nio.file.StandardOpenOption.WRITE)) {
                var bytes = java.nio.ByteBuffer.wrap(content);
                while (bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            }
            Files.move(staged, path, ATOMIC_MOVE, REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staged);
        }
    }
}
