package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.lordera.creation.sync.OpSyncFiles.Key;
import com.gaodynasty.lordera.creation.sync.OpSyncHistory.Outcome;
import com.google.gson.Gson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** 单写者。index.json 的原子替换是唯一提交点。恢复只触及日志列出的路径。 */
final class OpSyncJournal {
    private static final Gson JSON = new Gson();
    private final Path live, history, marker, index;
    record Tx(UUID actor, UUID id, String digest) {}
    record Result(Tx tx, int rev, boolean committed) {}
    record Edit(String key, String before, String after) {}
    record Intent(Tx tx, int rev, String oldIndex, String newIndex, List<Edit> edits) {}

    OpSyncJournal(Path live) {
        this.live = live;
        history = live.resolve(".op_sync_history");
        marker = history.resolve("pending.json");
        index = history.resolve("index.json");
    }

    static Tx push(UUID actor, UUID id, boolean force, List<OpSyncNetwork.PushChange> changes) {
        var fields = new TreeMap<String, List<String>>();
        for (var change : changes) {
            if (fields.put(change.key().toString(), List.of(Objects.toString(change.expectedServerHash(), "-"),
                    hash(change.content()))) != null) throw new IllegalArgumentException("Duplicate path");
        }
        return new Tx(actor, id, hash(("push/" + force + "/" + JSON.toJson(fields)).getBytes(StandardCharsets.UTF_8)));
    }

    static Tx rollback(UUID actor, UUID id, int target) {
        return new Tx(actor, id, hash(("rollback/" + target).getBytes(StandardCharsets.US_ASCII)));
    }

    private static String hash(byte[] data) { return data == null ? "-" : OpSyncFiles.hash(data); }
    private Path ticket(UUID actor, UUID id) {
        return history.resolve("results").resolve(actor.toString()).resolve(id + ".json");
    }
    private Path undo(int i) { return history.resolve(".undo").resolve(i + ".bin"); }

    private static byte[] encode(Object record) {
        byte[] data = JSON.toJson(record).getBytes(StandardCharsets.UTF_8);
        return (hash(data) + "\n" + new String(data, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
    }

    private static <T> T decode(byte[] bytes, Class<T> type) throws IOException {
        if (bytes.length < 66 || bytes[64] != '\n' ||
                !hash(Arrays.copyOfRange(bytes, 65, bytes.length)).equals(new String(bytes, 0, 64, StandardCharsets.US_ASCII)))
            throw new IOException("Corrupt sync journal or receipt");
        return JSON.fromJson(new String(bytes, 65, bytes.length - 65, StandardCharsets.UTF_8), type);
    }

    void requireClean() throws IOException {
        if (OpSyncFiles.check(marker, false)) throw new IOException("Pending sync recovery. Restart before writing");
    }

    Outcome lookup(UUID actor, UUID id, String digest) throws IOException {
        var data = OpSyncFiles.read(ticket(actor, id), 4096);
        if (data == null) {
            requireClean();
            return null;
        }
        var result = decode(data, Result.class);
        if (!actor.equals(result.tx.actor) || !id.equals(result.tx.id) || !digest.equals(result.tx.digest))
            return Outcome.error(result.rev, "tx_mismatch");
        return result.committed ? new Outcome(true, result.rev, "replayed", List.of())
                : Outcome.error(result.rev, "tx_aborted");
    }

    void prepare(Tx tx, int rev, byte[] newIndex, Map<Key, byte[]> before, Map<Key, byte[]> after) throws IOException {
        requireClean();
        var paths = new TreeSet<>(before.keySet());
        paths.addAll(after.keySet());
        var edits = new ArrayList<Edit>();
        for (Key key : paths) {
            byte[] old = before.get(key), next = after.get(key);
            if (Arrays.equals(old, next)) continue;
            if (old != null) OpSyncFiles.write(undo(edits.size()), old);
            edits.add(new Edit(key.toString(), hash(old), hash(next)));
        }
        writeIntent(tx, rev, newIndex, edits);
    }

    /** 增量准备日志：仅读取与备份本次实际变动的文件，避免全量读盘卡住服务器主线程。 */
    void prepareIncremental(Tx tx, int rev, byte[] newIndex, Map<Key, byte[]> beforeChanged,
                            Map<Key, byte[]> afterChanged) throws IOException {
        requireClean();
        var paths = new TreeSet<>(beforeChanged.keySet());
        paths.addAll(afterChanged.keySet());
        var edits = new ArrayList<Edit>();
        for (Key key : paths) {
            byte[] old = beforeChanged.get(key), next = afterChanged.get(key);
            if (Arrays.equals(old, next)) continue;
            if (old != null) OpSyncFiles.write(undo(edits.size()), old);
            edits.add(new Edit(key.toString(), hash(old), hash(next)));
        }
        writeIntent(tx, rev, newIndex, edits);
    }

    private void writeIntent(Tx tx, int rev, byte[] newIndex, List<Edit> edits) throws IOException {
        var intent = new Intent(tx, rev, hash(OpSyncFiles.read(index, 65536)), hash(newIndex), edits);
        var encoded = encode(intent);
        if (encoded.length > 512 * 1024 || newIndex.length > 65536) throw new IOException("Journal size exceeded");
        OpSyncFiles.write(marker, encoded);
    }

    void publish(byte[] newIndex) throws IOException {
        var intent = decode(OpSyncFiles.read(marker, 512 * 1024), Intent.class);
        if (!intent.newIndex.equals(hash(newIndex)) || !intent.oldIndex.equals(hash(OpSyncFiles.read(index, 65536))))
            throw new IOException("History changed during sync");
        for (Edit edit : intent.edits) {
            Path path = OpSyncFiles.file(live, Key.parse(edit.key));
            if (!edit.after.equals(hash(OpSyncFiles.read(path, OpSyncFiles.maxFile()))))
                throw new IOException("Live file changed before commit: " + edit.key);
        }
        OpSyncFiles.write(index, newIndex);
    }

    void recover() throws IOException {
        byte[] pending = OpSyncFiles.read(marker, 512 * 1024);
        if (pending == null) return;
        Intent intent = decode(pending, Intent.class);
        var tx = intent.tx;
        String actual = hash(OpSyncFiles.read(index, 65536));
        boolean committed = actual.equals(intent.newIndex);
        if (!committed && !actual.equals(intent.oldIndex)) throw new IOException("Unknown sync index. Preserve journal for recovery");
        // 先验证全部受影响路径和备份，避免覆盖停机后手工编辑的第三个版本。
        var repairs = new LinkedHashMap<Path, byte[]>();
        for (int i = 0; i < intent.edits.size(); i++) {
            Edit edit = intent.edits.get(i);
            Key key = Key.parse(edit.key);
            Path path = OpSyncFiles.file(live, key);
            String current = hash(OpSyncFiles.read(path, OpSyncFiles.maxFile()));
            String wanted = committed ? edit.after : edit.before;
            if (current.equals(wanted)) continue;
            if (!current.equals(edit.before) && !current.equals(edit.after))
                throw new IOException("Recovery conflict: " + key);
            Path source = committed ? OpSyncFiles.file(history.resolve("rev_" + intent.rev), key) : undo(i);
            byte[] data = wanted.equals("-") ? null : OpSyncFiles.read(source, OpSyncFiles.maxFile());
            if (!hash(data).equals(wanted)) throw new IOException("Damaged recovery source: " + key);
            repairs.put(path, data);
        }
        for (var repair : repairs.entrySet()) OpSyncFiles.write(repair.getKey(), repair.getValue());
        var result = new Result(tx, committed ? intent.rev : intent.rev - 1, committed);
        OpSyncFiles.write(ticket(tx.actor, tx.id), encode(result));
        OpSyncFiles.write(marker, null);
        for (int i = 0; i < intent.edits.size(); i++) {
            try { OpSyncFiles.write(undo(i), null); }
            catch (IOException ignored) { /* 不再引用的备份将在下次事务覆盖 */ }
        }
    }
}
