package com.gaodynasty.gdynworld.internal.script;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/** 内容版本与传输批次分离。按路径排序，长度前缀避免分隔符歧义。 */
public record ClientManifest(Map<String, String> hashes, String version) {
    public static final int MAX_FILES = 128, MAX_TOTAL = 16 * 1024 * 1024;
    public ClientManifest {
        hashes = Map.copyOf(hashes);
        if (hashes.size() > MAX_FILES || !digest(hashes).equals(version))
            throw new IllegalArgumentException("Invalid script manifest");
    }

    public static ClientManifest of(Map<String, String> sources) {
        var hashes = new TreeMap<String, String>();
        int total = 0;
        for (var entry : sources.entrySet()) {
            var bytes = entry.getValue().getBytes(StandardCharsets.UTF_8);
            if (bytes.length > ScriptImports.TEXT_LIMIT || (total += bytes.length) > MAX_TOTAL)
                throw new IllegalArgumentException("Script size limit exceeded");
            hashes.put(entry.getKey(), HexFormat.of().formatHex(sha().digest(bytes)));
        }
        return new ClientManifest(hashes, digest(hashes));
    }

    private static MessageDigest sha() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static String digest(Map<String, String> hashes) {
        var digest = sha();
        new TreeMap<>(hashes).forEach((path, hash) -> {
            if (!path.endsWith(".java") || path.length() > 240 || path.startsWith("/")
                    || path.contains("..") || path.contains("\\") || path.contains(":") || path.contains("//")
                    || !hash.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid manifest entry");
            var name = path.getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(4).putInt(name.length).array());
            digest.update(name);
            digest.update(HexFormat.of().parseHex(hash));
        });
        return HexFormat.of().formatHex(digest.digest());
    }

    /** 只从已验证且仍在新清单中的内容组装。删除无需特殊包，空清单也能切换。 */
    public static final class Incoming {
        private final ClientManifest target;
        private final Map<String, String> sources = new HashMap<>();
        private final java.util.Set<String> seen = new java.util.HashSet<>();
        private int bytes;
        private int remaining;

        public Incoming(ClientManifest target, int count, Map<String, String> cache) {
            if (count < 0 || count > target.hashes.size()) throw new IllegalArgumentException("Invalid file count");
            this.target = target;
            remaining = count;
            for (String path : target.hashes.keySet()) {
                if (cache.containsKey(path)) sources.put(path, cache.get(path));
            }
        }

        public void accept(String path, String text) {
            if (remaining <= 0 || !target.hashes.containsKey(path) || !seen.add(path))
                throw new IllegalArgumentException("Unexpected script");
            byte[] data = text.getBytes(StandardCharsets.UTF_8);
            if (data.length > ScriptImports.TEXT_LIMIT || (bytes += data.length) > MAX_TOTAL
                    || !target.hashes.get(path).equals(HexFormat.of().formatHex(sha().digest(data))))
                throw new IllegalArgumentException("Invalid script content");
            sources.put(path, text);
            remaining--;
        }

        public boolean complete() { return remaining == 0; }

        public Map<String, String> finish() {
            if (!complete() || !target.equals(of(sources))) throw new IllegalArgumentException("Incomplete script snapshot");
            return Map.copyOf(sources);
        }
    }
}
