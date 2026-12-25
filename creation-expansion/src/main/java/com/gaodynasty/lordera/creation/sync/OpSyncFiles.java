package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.gdynworld.api.script.ScriptImport.Root;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

final class OpSyncFiles {
    static final int MAX_PATH = 240;
    static int maxFile() { return OpSyncConfig.maxFileBytes(); }
    static int maxFiles() { return OpSyncConfig.maxFiles(); }
    static long maxTreeBytes() { return OpSyncConfig.maxTreeBytes(); }
    static final Map<Root, Set<String>> SUFFIXES = Map.of(
            Root.SCRIPTS, Set.of(".java"), Root.CLIENT_SCRIPTS, Set.of(".java"),
            Root.SHADERS, Set.of(".fsh", ".vsh", ".glsl", ".json"),
            Root.ASSETS, Set.of(".png", ".mcmeta", ".json", ".obj", ".mtl", ".glb", ".ogg", ".wav"),
            Root.LANG, Set.of(".json"), Root.VFX, Set.of(".json"));

    private OpSyncFiles() {}

    record Key(Root root, String path) implements Comparable<Key> {
        Key {
            if (root == null || path == null || path.isBlank() || path.length() > MAX_PATH
                    || path.contains("\\") || !SUFFIXES.get(root).stream().anyMatch(path::endsWith)) {
                throw new IllegalArgumentException("Invalid sync file: " + root + ":" + path);
            }
            String[] parts = path.split("/", -1);
            for (String part : parts) {
                if (ignored(part) || part.isEmpty() || part.endsWith(".") || part.endsWith(" ")
                        || part.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])([.].*)?")
                        || part.chars().anyMatch(c -> c < 32 || ":<>\"|?*~".indexOf(c) >= 0)) {
                    throw new IllegalArgumentException("Invalid path component: " + path);
                }
            }
            if ((root == Root.SCRIPTS && parts.length > 1 && parts[0].equalsIgnoreCase("lang"))
                    || (root == Root.LANG && ((parts.length != 1 && parts.length != 2) || !net.minecraft.resources.ResourceLocation.isValidPath(path)))
                    || ((root == Root.ASSETS || root == Root.SHADERS || root == Root.VFX) && !net.minecraft.resources.ResourceLocation.isValidPath(path))) {
                throw new IllegalArgumentException("Invalid path in " + root + ": " + path);
            }
        }

        static Key parse(String key) {
            int split = key.indexOf(':');
            if (split < 1) throw new IllegalArgumentException("Invalid sync file key: " + key);
            return new Key(Root.valueOf(key.substring(0, split)), key.substring(split + 1));
        }

        @Override public String toString() { return root.name() + ":" + path; }
        @Override public int compareTo(Key other) { return toString().compareTo(other.toString()); }
    }

    record FileMeta(Key key, String sha256, int sizeBytes) {
        FileMeta {
            if (!isHash(sha256) || sizeBytes < 0 || sizeBytes > maxFile()) {
                throw new IllegalArgumentException("Invalid file metadata for " + key);
            }
        }
    }

    static Path gameRoot() {
        return FMLPaths.GAMEDIR.get().toAbsolutePath().normalize().resolve("gdynworld");
    }

    static String kindDir(Root root) {
        return switch (root) {
            case SCRIPTS -> Packs.SERVER_SCRIPTS;
            case CLIENT_SCRIPTS -> Packs.CLIENT_SCRIPTS;
            case SHADERS -> Packs.SHADERS;
            case ASSETS -> Packs.ASSETS;
            case LANG -> Packs.LANG;
            case VFX -> Packs.VFX;
        };
    }

    /** 正在用的那份问核心（测试时脚本包在别处），历史版本里的就在它自己下面。 */
    private static Path packs(Path base) {
        Path game = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get();   // 离线检查时没有
        return game != null && base.normalize().equals(game.resolve("gdynworld").normalize()) ? Packs.globalRoot() : base.resolve("packs");
    }

    static boolean isPacksLayout(Path base) {
        return Files.isDirectory(packs(base));
    }

    static Path directory(Path base, Root root) {
        return base.resolve(switch (root) {
            case SCRIPTS -> "server_scripts";
            case CLIENT_SCRIPTS -> "client_scripts";
            case SHADERS -> "shaders";
            case ASSETS -> "assets";
            case LANG -> "server_scripts/lang";
            case VFX -> "vfx";
        });
    }

    static Path file(Path base, Key key) {
        if (isPacksLayout(base)) {
            String p = key.path();
            int slash = p.indexOf('/');
            String packId = slash > 0 ? p.substring(0, slash) : Packs.LOCAL;
            String rel = slash > 0 ? p.substring(slash + 1) : p;
            Path packsDir = packs(base).normalize();
            Path dir = packsDir.resolve(packId).resolve(kindDir(key.root())).normalize();
            Path path = dir.resolve(rel).normalize();
            if (!dir.startsWith(packsDir) || !path.startsWith(dir)) {
                throw new IllegalArgumentException("File outside sync pack directory: " + key);
            }
            return path;
        }
        Path directory = directory(base, key.root()).normalize();
        Path path = directory.resolve(key.path()).normalize();
        if (!path.startsWith(directory)) throw new IllegalArgumentException("File outside sync directory: " + key);
        return path;
    }

    /**
     * 将客户端上传的旧路径（未带 {@code <packId>/} 前缀）自动路由到服务端对应的脚本包，
     * 兼容旧版客户端直接向已分包的 0.3.4 服务端推送资源。
     */
    static Key resolveIncomingKey(Key key) {
        String p = key.path();
        int slash = p.indexOf('/');
        if (slash > 0) {
            String first = p.substring(0, slash);
            if (Packs.LOCAL.equals(first) || Packs.get(first) != null) {
                return key;
            }
        }
        String kd = kindDir(key.root());
        // 1. 优先匹配已有同名文件的可写包
        for (Packs.Pack pack : Packs.active()) {
            if (pack.zipped()) continue;
            if (Files.isRegularFile(pack.dir(kd).resolve(p))) {
                return new Key(key.root(), pack.id() + "/" + p);
            }
        }
        // 2. 其次按 friends/<name>/ 自动归入 friends_<name> 包
        String[] segs = p.split("/");
        for (int i = 0; i + 1 < segs.length; i++) {
            if ("friends".equalsIgnoreCase(segs[i])) {
                String candidate = "friends_" + segs[i + 1].toLowerCase(java.util.Locale.ROOT);
                Packs.Pack pack = Packs.get(candidate);
                if (pack != null && !pack.zipped()) {
                    return new Key(key.root(), pack.id() + "/" + p);
                }
            }
        }
        // 3. 兜底归入可写包 local
        return new Key(key.root(), Packs.LOCAL + "/" + p);
    }

    static void init(Path base) throws IOException {
        for (Root root : Root.values()) {
            Path dir = directory(base, root);
            check(dir, true);
            Files.createDirectories(dir);
        }
    }

    private static boolean ignored(String name) {
        return name.startsWith(".") || name.equalsIgnoreCase("out") || name.equalsIgnoreCase("build")
                || name.toLowerCase(java.util.Locale.ROOT).endsWith(".remote");
    }

    static Map<Key, FileMeta> scan(Path base) throws IOException {
        return scan(base, key -> true);
    }

    static Map<Key, FileMeta> scan(Path base, java.util.function.Predicate<Key> includes) throws IOException {
        return scan(base, includes, Map.of(), null);
    }

    /**
     * Manifest-only cache keyed by (mtime, size, file key). Push checks, snapshots and downloads still verify the
     * actual bytes. Safe to scan on a background thread while the server thread invalidates entries.
     */
    static final class ManifestHashes {
        private volatile Map<Path, CachedHash> hashes = new java.util.concurrent.ConcurrentHashMap<>();

        /** Full scan of {@code root}; entries for files that disappeared are dropped. */
        Map<Key, FileMeta> scan(Path root) throws IOException {
            var next = new java.util.concurrent.ConcurrentHashMap<Path, CachedHash>();
            var files = OpSyncFiles.scan(root, key -> true, hashes, next);
            hashes = next;
            return files;
        }

        Map<Key, FileMeta> scanPack(Path base, String pack) throws IOException {
            if (!Packs.ID.matcher(pack).matches() || ignored(pack)) throw new IOException("Invalid pack");
            var manifest = packs(base).resolve(pack).resolve("pack.json");
            // A disappearing pack must never look like an empty upload with delete=true.
            if (!check(manifest, false)) throw new IOException("Pack missing");
            var next = new java.util.concurrent.ConcurrentHashMap<Path, CachedHash>();
            var files = OpSyncFiles.scan(base, k -> true, hashes, next, pack);
            if (!check(manifest, false)) throw new IOException("Pack removed while scanning");
            hashes = next;
            return files;
        }

        /** Partial scan. Entries outside the scope stay cached; stale ones are rejected by their attributes. */
        Map<Key, FileMeta> scan(Path root, java.util.function.Predicate<Key> includes) throws IOException {
            var next = new java.util.concurrent.ConcurrentHashMap<Path, CachedHash>();
            var files = OpSyncFiles.scan(root, includes, hashes, next);
            var merged = hashes.size() > 4L * maxFiles() ? new java.util.concurrent.ConcurrentHashMap<Path, CachedHash>()
                    : new java.util.concurrent.ConcurrentHashMap<>(hashes);
            merged.putAll(next);
            hashes = merged;
            return files;
        }

        void invalidate(Path path) {
            hashes.remove(path);
        }

        void clear() {
            hashes = new java.util.concurrent.ConcurrentHashMap<>();
        }
    }

    private record CachedHash(long lastModifiedMillis, long sizeBytes, Object fileKey, String hash) {
        boolean matches(BasicFileAttributes attrs) {
            return lastModifiedMillis == attrs.lastModifiedTime().toMillis() && sizeBytes == attrs.size()
                    && java.util.Objects.equals(fileKey, attrs.fileKey());
        }
    }

    private static Map<Key, FileMeta> scan(Path base, java.util.function.Predicate<Key> includes,
                                           Map<Path, CachedHash> previous, Map<Path, CachedHash> next) throws IOException {
        return scan(base, includes, previous, next, null);
    }

    private static Map<Key, FileMeta> scan(Path base, java.util.function.Predicate<Key> includes,
                                           Map<Path, CachedHash> previous, Map<Path, CachedHash> next,
                                           String onlyPack) throws IOException {
        var result = new TreeMap<Key, FileMeta>();
        var destinations = new java.util.HashSet<Path>();
        if (onlyPack != null || isPacksLayout(base)) {
            Path packsDir = packs(base);
            try (var packStream = onlyPack == null ? Files.list(packsDir) : java.util.stream.Stream.of(packsDir.resolve(onlyPack))) {
                var packDirs = packStream.filter(Files::isDirectory).sorted().toList();
                for (Path packDir : packDirs) {
                    String packId = packDir.getFileName().toString();
                    if (ignored(packId) || !Packs.ID.matcher(packId).matches()) continue;
                    // 仅扫真实包（含 pack.json）或快照里的子目录
                    if (base.equals(gameRoot()) && !Files.exists(packDir.resolve("pack.json"))) continue;
                    for (Root root : Root.values()) {
                        Path directory = packDir.resolve(kindDir(root));
                        if (!check(directory, true)) continue;
                        scanRootDir(base, directory, root, packId + "/", includes, previous, next, result, destinations);
                    }
                }
            }
            return result;
        }
        for (Root root : Root.values()) {
            Path directory = directory(base, root);
            if (!check(directory, true)) continue;
            scanRootDir(base, directory, root, "", includes, previous, next, result, destinations);
        }
        return result;
    }

    private static void scanRootDir(Path base, Path directory, Root root, String keyPrefix,
                                    java.util.function.Predicate<Key> includes,
                                    Map<Path, CachedHash> previous, Map<Path, CachedHash> next,
                                    TreeMap<Key, FileMeta> result, java.util.HashSet<Path> destinations) throws IOException {
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attrs) throws IOException {
                if (!path.equals(directory) && (ignored(path.getFileName().toString())
                        || (root == Root.SCRIPTS && path.getParent().equals(directory)
                            && path.getFileName().toString().equalsIgnoreCase("lang"))
                        || root == Root.LANG || !path.toRealPath().equals(path))) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
                String name = path.getFileName().toString();
                if (!attrs.isRegularFile() || ignored(name) || !SUFFIXES.get(root).stream().anyMatch(name::endsWith)
                        || !path.toRealPath().equals(path)) {
                    return FileVisitResult.CONTINUE;
                }
                String rel = directory.relativize(path).toString().replace('\\', '/');
                var key = new Key(root, keyPrefix + rel);
                if (!includes.test(key)) return FileVisitResult.CONTINUE;
                if (!destinations.add(file(base, key)) || result.size() >= maxFiles()) {
                    throw new IOException("Too many files or duplicate path: " + key);
                }
                CachedHash entry = previous.get(path);
                if (entry == null || !entry.matches(attrs)) {
                    byte[] content = readBounded(path, maxFile());
                    entry = new CachedHash(attrs.lastModifiedTime().toMillis(), content.length, attrs.fileKey(), hash(content));
                }
                if (next != null) next.put(path, entry);
                result.put(key, new FileMeta(key, entry.hash(), (int) entry.sizeBytes()));
                return FileVisitResult.CONTINUE;
            }
        });
    }

    static Map<Key, byte[]> snapshot(Path base, Map<Key, FileMeta> manifest) throws IOException {
        var files = new LinkedHashMap<Key, byte[]>();
        long total = 0;
        long limit = maxTreeBytes();
        for (FileMeta meta : manifest.values()) {
            total += meta.sizeBytes();
            if (total > limit) throw new IOException("Snapshot exceeds " + limit + " bytes");
            files.put(meta.key(), readMatching(base, meta));
        }
        return files;
    }

    static byte[] readMatching(Path base, FileMeta meta) throws IOException {
        Path path = file(base, meta.key());
        byte[] data = read(path, maxFile());
        if (data == null || data.length != meta.sizeBytes() || !hash(data).equals(meta.sha256())) {
            throw new IOException("File changed during sync: " + meta.key());
        }
        return data;
    }

    static String manifestHash(Map<Key, FileMeta> files) {
        var digest = sha256();
        files.values().stream().sorted(java.util.Comparator.comparing(FileMeta::key)).forEach(meta -> {
            digest.update(meta.key().toString().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(meta.sha256().getBytes(StandardCharsets.US_ASCII));
        });
        return HexFormat.of().formatHex(digest.digest());
    }

    static String hash(byte[] data) {
        return HexFormat.of().formatHex(sha256().digest(data));
    }

    static boolean isHash(String hash) {
        return hash != null && hash.matches("[0-9a-f]{64}");
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] read(Path path, int limit) throws IOException {
        return check(path, false) ? readBounded(path, limit) : null;
    }

    private static byte[] readBounded(Path path, int limit) throws IOException {
        try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = stream.readNBytes(limit + 1);
            if (bytes.length > limit) throw new IOException("File exceeds " + limit + " bytes: " + path);
            return bytes;
        }
    }

    static void write(Path path, byte[] data) throws IOException {
        check(path, false);
        if (data == null) {
            Files.deleteIfExists(path);
            return;
        }
        Files.createDirectories(path.getParent());
        Path staged = Files.createTempFile(path.getParent(), ".sync-", ".tmp");
        try {
            try (var channel = java.nio.channels.FileChannel.open(staged, java.nio.file.StandardOpenOption.WRITE)) {
                var buf = java.nio.ByteBuffer.wrap(data);
                while (buf.hasRemaining()) channel.write(buf);
                channel.force(true);
            }
            Files.move(staged, path, ATOMIC_MOVE, REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    /** Check every existing component, including Windows junctions. */
    static boolean check(Path path, boolean directory) throws IOException {
        Path absolute = path.toAbsolutePath().normalize();
        Path current = absolute.getRoot();
        for (Path component : absolute) {
            current = current.resolve(component);
            BasicFileAttributes attrs;
            try {
                attrs = Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (NoSuchFileException e) {
                return false;
            }
            boolean expectDirectory = !current.equals(absolute) || directory;
            if (attrs.isSymbolicLink() || attrs.isOther() || !current.toRealPath().equals(current)
                    || (expectDirectory ? !attrs.isDirectory() : !attrs.isRegularFile())) {
                throw new IOException("Unsafe sync path: " + current);
            }
        }
        return true;
    }
}
