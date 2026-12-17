package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.gdynworld.api.script.ScriptImport.Root;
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
            Root.ASSETS, Set.of(".png", ".mcmeta", ".json", ".obj", ".mtl", ".glb", ".ogg"),
            Root.LANG, Set.of(".json"));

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
                    || (root == Root.LANG && (parts.length != 1 || !net.minecraft.resources.ResourceLocation.isValidPath(path)))
                    || ((root == Root.ASSETS || root == Root.SHADERS) && !net.minecraft.resources.ResourceLocation.isValidPath(path))) {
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

    static Path directory(Path base, Root root) {
        return base.resolve(switch (root) {
            case SCRIPTS -> "server_scripts";
            case CLIENT_SCRIPTS -> "client_scripts";
            case SHADERS -> "shaders";
            case ASSETS -> "assets";
            case LANG -> "server_scripts/lang";
        });
    }

    static Path file(Path base, Key key) {
        Path directory = directory(base, key.root()).normalize();
        Path path = directory.resolve(key.path()).normalize();
        if (!path.startsWith(directory)) throw new IllegalArgumentException("File outside sync directory: " + key);
        return path;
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

    /** Manifest-only cache. Push checks, snapshots and downloads still verify the actual bytes. */
    static final class ManifestHashes {
        private Map<Path, CachedHash> hashes = new LinkedHashMap<>();

        Map<Key, FileMeta> scan(Path root) throws IOException {
            var next = new LinkedHashMap<Path, CachedHash>();
            var files = OpSyncFiles.scan(root, key -> true, hashes, next);
            hashes = next;
            return files;
        }

        void invalidate(Path path) {
            hashes.remove(path);
        }

        void clear() {
            hashes.clear();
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
        var result = new TreeMap<Key, FileMeta>();
        var destinations = new java.util.HashSet<Path>();
        for (Root root : Root.values()) {
            Path directory = directory(base, root);
            if (!check(directory, true)) continue;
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
                    var key = new Key(root, directory.relativize(path).toString().replace('\\', '/'));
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
        return result;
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
