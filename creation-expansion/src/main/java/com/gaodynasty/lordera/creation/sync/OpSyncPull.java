package com.gaodynasty.lordera.creation.sync;

import com.google.gson.Gson;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.Key;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

/** Local undo log. The marker is removed only after all files and the baseline have landed. */
final class OpSyncPull {
    private static final Gson JSON = new Gson();
    private static final int LIMIT = 12 * 1024 * 1024;
    private final Path mirror;
    private final Path marker;
    private final Map<Path, byte[]> writes = new LinkedHashMap<>();
    private final List<Edit> edits = new ArrayList<>();
    private record Edit(String key, boolean compare, String before, String after) {}
    private record Plan(String server, List<Edit> edits) {}

    OpSyncPull(Path mirror) {
        this.mirror = mirror;
        marker = mirror.resolve(".sync_state/pull.pending");
    }

    private Path target(String server, String key, boolean compare) {
        if (key.isEmpty()) {
            if (!server.matches("local|[a-f0-9]{16}")) throw new IllegalArgumentException("Invalid server");
            return marker.resolveSibling(server + ".json");
        }
        Path path = OpSyncFiles.file(mirror, Key.parse(key));
        return compare ? path.resolveSibling(path.getFileName() + ".remote") : path;
    }

    private Path backup(String hash) {
        if (!OpSyncFiles.isHash(hash)) throw new IllegalArgumentException("Invalid backup hash");
        return marker.resolveSibling("pull.undo").resolve(hash);
    }

    private static String hash(byte[] value) {
        return value == null ? "-" : OpSyncFiles.hash(value);
    }

    void stage(Key key, boolean compare, String expected, byte[] content) throws IOException {
        add("", key.toString(), compare, expected, content);
    }

    private void add(String server, String key, boolean compare, String expected, byte[] content) throws IOException {
        var dest = target(server, key, compare);
        byte[] old = OpSyncFiles.read(dest, key.isEmpty() ? LIMIT : OpSyncFiles.maxFile());
        String before = hash(old), after = hash(content);
        if (expected != null && !expected.equals(before)) throw new IOException("Local edit during pull: " + key);
        if (before.equals(after)) return;
        if (writes.containsKey(dest)) throw new IOException("Duplicate pull destination");
        if (old != null) OpSyncFiles.write(backup(before), old);
        edits.add(new Edit(key, compare, before, after));
        writes.put(dest, content);
    }

    void commit(String server, byte[] baseline) throws IOException {
        prepare(server, baseline);
        try {
            int i = 0;
            for (var entry : writes.entrySet()) {
                var edit = edits.get(i++);
                if (!edit.before.equals(hash(OpSyncFiles.read(entry.getKey(), LIMIT))))
                    throw new IOException("Local edit during pull: " + edit.key);
                OpSyncFiles.write(entry.getKey(), entry.getValue());
            }
            OpSyncFiles.write(marker, null);
        } catch (IOException | RuntimeException failure) {
            recover();
            throw failure;
        }
        cleanup(edits);
    }

    void prepare(String server, byte[] baseline) throws IOException {
        if (OpSyncFiles.check(marker, false)) throw new IOException("Unfinished pull");
        add(server, "", false, null, baseline);
        byte[] plan = JSON.toJson(new Plan(server, edits)).getBytes(StandardCharsets.UTF_8);
        if (plan.length > LIMIT || baseline.length > 4 * 1024 * 1024) throw new IOException("Pull metadata too large");
        OpSyncFiles.write(marker, plan);
    }

    boolean recover() throws IOException {
        byte[] data = OpSyncFiles.read(marker, LIMIT);
        if (data == null) return false;
        var plan = JSON.fromJson(new String(data, StandardCharsets.UTF_8), Plan.class);
        for (var edit : plan.edits.reversed()) {
            Path dest = target(plan.server, edit.key, edit.compare);
            String current = hash(OpSyncFiles.read(dest, LIMIT));
            // Keep any newer editor save. The restored baseline will expose it as a local change.
            if (!current.equals(edit.after)) continue;
            byte[] old = edit.before.equals("-") ? null : OpSyncFiles.read(backup(edit.before), LIMIT);
            if (!edit.before.equals(hash(old))) throw new IOException("Damaged pull undo data");
            OpSyncFiles.write(dest, old);
        }
        OpSyncFiles.write(marker, null);
        cleanup(plan.edits);
        return true;
    }

    private void cleanup(List<Edit> entries) {
        for (var edit : entries) if (!edit.before.equals("-")) {
            try { OpSyncFiles.write(backup(edit.before), null); }
            catch (IOException ignored) { /* marker already closed */ }
        }
    }
}
