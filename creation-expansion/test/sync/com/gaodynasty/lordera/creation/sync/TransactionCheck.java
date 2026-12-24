package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.gdynworld.api.script.ScriptImport.Root;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.Key;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class TransactionCheck {
    private static final Key A = new Key(Root.SCRIPTS, "a.java");
    private static final Key B = new Key(Root.SCRIPTS, "b.java");
    private static final Key C = new Key(Root.SCRIPTS, "c.java");
    private static final UUID user = new UUID(11, 12), id = new UUID(13, 14);
    private static final byte[] old = {1}, next = {2}, index = {3};
    private static final Map<Key,byte[]> before = Map.of(A, old, B, old);
    private static final Map<Key,byte[]> after = Map.of(A, next, C, next);
    private static final OpSyncJournal.Tx tx = OpSyncJournal.rollback(user, id, 1);

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    private static void write(Path root, Key key, byte[] bytes) throws IOException {
        OpSyncFiles.write(OpSyncFiles.file(root, key), bytes);
    }

    private static void interrupt(Path root, int step) throws IOException {
        var journal = new OpSyncJournal(root);
        for (var e : before.entrySet()) write(root, e.getKey(), e.getValue());
        for (var e : after.entrySet()) write(root.resolve(".op_sync_history/rev_1"), e.getKey(), e.getValue());
        journal.prepare(tx, 1, index, before, after);
        if (step >= 1) write(root, A, next);
        if (step >= 2) write(root, B, null);
        if (step >= 3) write(root, C, next);
        if (step >= 4) journal.publish(index);
    }

    private static void verify(Path root, boolean commit) throws Exception {
        var journal = new OpSyncJournal(root);
        journal.recover();
        journal.recover();
        for (var key : List.of(A, B, C)) {
            byte[] actual = OpSyncFiles.read(OpSyncFiles.file(root, key), 8);
            check(Arrays.equals(actual, (commit ? after : before).get(key)));
        }
        var result = journal.lookup(user, id, tx.digest());
        check(result != null && result.ok() == commit && result.rev() == (commit ? 1 : 0));
        check(result.equals(journal.lookup(user, id, tx.digest())));
        check(journal.lookup(user, id, OpSyncJournal.rollback(user, id, 2).digest()).code().equals("tx_mismatch"));
        check(journal.lookup(UUID.randomUUID(), id, tx.digest()) == null);
    }

    private static OpSyncFiles.FileMeta meta(Root root, String path) {
        return new OpSyncFiles.FileMeta(new Key(root, path), OpSyncFiles.hash(old), old.length);
    }

    /** 包所有者只读得到自己的包：跳目录的写法建不出来，查权限的包就是真正去读的那个包。 */
    private static void ownerPaths() throws IOException {
        for (String path : List.of("mine/../other/A.java", "../other/A.java", "mine/../../secret.java", "mine/./A.java", "/etc/A.java", "mine//A.java",
                "mine\\..\\other\\A.java", "C:/x/A.java", "mine/A.java/..", "mine/.. /A.java", "mine/.../A.java", "mine/pack.json", "owners.json")) {
            try {
                new Key(Root.SCRIPTS, path);
            } catch (IllegalArgumentException expected) {
                continue;
            }
            throw new AssertionError("Accepted " + path);
        }
        var game = Files.createTempDirectory(Path.of("build").toAbsolutePath(), "owner-check-");
        Path packs = Files.createDirectories(game.resolve("packs"));
        for (var m : List.of(meta(Root.SCRIPTS, "mine/a/A.java"), meta(Root.ASSETS, "mine/x.png"), meta(Root.LANG, "mine/zh_cn.json"), meta(Root.SCRIPTS, "mine.java")))
            check(OpSyncFiles.file(game, m.key()).startsWith(packs.resolve(OpSyncNetwork.packOf(m.key()))));
        java.util.function.Predicate<String> mine = Set.of("mine", "mine.java")::contains;
        check(OpSyncNetwork.within(List.of(meta(Root.SCRIPTS, "mine/A.java"), meta(Root.VFX, "mine/fire.json")), mine));
        check(!OpSyncNetwork.within(List.of(meta(Root.SCRIPTS, "mine/A.java"), meta(Root.SCRIPTS, "other/A.java")), mine));
        check(!OpSyncNetwork.within(List.of(meta(Root.SCRIPTS, "mine2/A.java")), mine));
        check(!OpSyncNetwork.within(List.of(meta(Root.SCRIPTS, "mine.java")), mine));   // 没写包的在 local 里，包名取成 mine.java 也不行
        check(!OpSyncNetwork.within(List.of(), mine));
        System.out.println("PASS pack owners read only their own packs");
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 2) {
            var root = Path.of(args[0]).toRealPath();
            check(root.getParent().equals(Path.of("build").toRealPath()) && root.getFileName().toString().startsWith("tx-check-"));
            interrupt(root, Integer.parseInt(args[1]));
            Runtime.getRuntime().halt(83); // child JVM only: no shutdown hooks
        }
        for (int step = 0; step <= 4; ++step) {
            var root = Files.createTempDirectory(Path.of("build").toAbsolutePath(), "tx-check-");
            var pb = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    TransactionCheck.class.getName(), root.toString(), Integer.toString(step)).inheritIO();
            pb.environment().put("CLASSPATH", System.getProperty("java.class.path"));
            var process = pb.start();
            check(process.waitFor(40, TimeUnit.SECONDS) && process.exitValue() == 83);
            verify(root, step == 4);
        }
        var root = Files.createTempDirectory(Path.of("build").toAbsolutePath(), "tx-check-");
        interrupt(root, 2);
        write(root, A, new byte[]{9});
        try {
            new OpSyncJournal(root).recover();
            throw new AssertionError("Overwrote an external edit");
        } catch (IOException expected) {
            check(expected.getMessage().contains("Recovery conflict"));
        }
        check(Files.exists(root.resolve(".op_sync_history/pending.json")));
        write(root, A, next);
        verify(root, false);
        var redo = Files.createTempDirectory(Path.of("build").toAbsolutePath(), "tx-check-");
        interrupt(redo, 4);
        write(redo, A, old);
        verify(redo, true);
        var change = new OpSyncNetwork.PushChange(A, null, next);
        var other = new OpSyncNetwork.PushChange(B, null, null);
        var push = OpSyncJournal.push(user, id, false, List.of(change, other));
        check(push.equals(OpSyncJournal.push(user, id, false, List.of(other, change))));
        check(!push.equals(OpSyncJournal.push(user, id, true, List.of(change, other))));
        var mirror = Files.createTempDirectory(Path.of("build").toAbsolutePath(), "pull-check-");
        write(mirror, A, old);
        write(mirror, B, old);
        Path baseline = mirror.resolve(".sync_state/local.json");
        OpSyncFiles.write(baseline, old);
        check(OpSyncState.workspace(mirror, "local").equals(mirror));
        var alternate = OpSyncState.workspace(mirror, "0123456789abcdef");
        check(!alternate.equals(mirror));
        check(!Files.exists(OpSyncFiles.file(alternate, A)));
        var mixed = Files.createTempDirectory(Path.of("build").toAbsolutePath(), "mixed-check-");
        OpSyncFiles.write(mixed.resolve(".sync_state/local.json"), old);
        OpSyncFiles.write(mixed.resolve(".sync_state/0123456789abcdef.json"), old);
        check(!OpSyncState.workspace(mixed, "local").equals(mixed));
        check(!OpSyncState.workspace(mixed, "0123456789abcdef").equals(mixed));
        var pull = new OpSyncPull(mirror);
        pull.stage(A, false, OpSyncFiles.hash(old), next);
        pull.stage(B, false, OpSyncFiles.hash(old), null);
        pull.stage(C, false, "-", next);
        pull.prepare("local", next);
        write(mirror, A, next);
        write(mirror, B, null);
        write(mirror, C, index); // editor wrote a different value after the interruption
        OpSyncFiles.write(baseline, next);
        check(new OpSyncPull(mirror).recover());
        check(!new OpSyncPull(mirror).recover());
        check(Arrays.equals(Files.readAllBytes(baseline), old));
        check(Arrays.equals(Files.readAllBytes(OpSyncFiles.file(mirror, A)), old));
        check(Arrays.equals(Files.readAllBytes(OpSyncFiles.file(mirror, B)), old));
        check(Arrays.equals(Files.readAllBytes(OpSyncFiles.file(mirror, C)), index));
        var retry = new OpSyncPull(mirror);
        retry.stage(A, false, OpSyncFiles.hash(old), next);
        retry.stage(B, false, OpSyncFiles.hash(old), null);
        retry.commit("local", next);
        check(!Files.exists(OpSyncFiles.file(mirror, B)));
        check(Arrays.equals(Files.readAllBytes(baseline), next));
        check(Arrays.equals(Files.readAllBytes(OpSyncFiles.file(mirror, A)), next));
        ownerPaths();
        System.out.println("PASS interrupted mirror, external edits, baseline rollback and retry");
        System.out.println("PASS five interrupted JVMs, rollback, redo, duplicate lookup, transaction identity, external edits");
    }
}
