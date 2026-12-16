package com.gaodynasty.gdynworld.internal.script;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.neoforged.fml.ModList;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Run with gradlew clientSyncCheck. No game process, server files or network required. */
public final class ClientSyncCheck {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    private static void reject(Runnable op) {
        try {
            op.run();
            throw new AssertionError("Accepted invalid transfer");
        } catch (IllegalArgumentException expected) {}
    }

    private static void updateMutation() throws Exception {
        var host = new ScriptHost(new Object(), null, 1);
        var seen = new java.util.ArrayList<String>();
        var edit = new Runnable[1];
        var def = com.gaodynasty.gdynworld.api.script.ScriptDef.npc("test:reentrant")
                .update(1, (self, owner) -> edit[0].run());
        var type = new ScriptType(def.snapshot(), "test", "test:reentrant");
        var first = new ScriptHost.Attached(type, type.instantiate(), new AttachmentList.Rec(1, type.id, null, null));
        var old = new ScriptHost.Attached(type, type.instantiate(), new AttachmentList.Rec(2, type.id, null, null));
        var keep = new ScriptHost.Attached(type, type.instantiate(), new AttachmentList.Rec(3, type.id, null, null));
        var replacement = new ScriptHost.Attached(type, type.instantiate(), old.rec());
        host.attached.addAll(List.of(first, old, keep));
        host.index();
        var snapshot = host.updates();
        check(snapshot == host.updates());
        edit[0] = () -> {
            host.attached.remove(first);
            host.attached.remove(old);
            host.attached.add(0, replacement);
            host.index();
        };
        for (var a : snapshot) {
            if (!host.activeUpdate(snapshot, a)) continue;
            seen.add(Long.toString(a.rec().id));
            if (a == first) type.updates.getFirst().method().invoke(a.script(), new Object[]{null});
        }
        check(seen.equals(List.of("1", "3")));
        check(!host.activeUpdate(snapshot, first) && !host.activeUpdate(snapshot, old));
        check(host.updates().length == 2 && host.updates()[0] == replacement);
        host.alive = false;
        check(!host.activeUpdate(snapshot, keep));
        System.out.println("PASS @Update self removal, replacement, reorder, surviving callback and detach");
    }

    public static void main(String[] args) throws Exception {
        ModList.of(List.of(), List.of());
        updateMutation();
        var original = com.gaodynasty.gdynworld.api.script.ScriptModel.define("test:ornament");
        var model = original.geometry("server:models/gem").texture("server:models/blue")
                .attach(com.gaodynasty.gdynworld.api.script.ScriptModel.Bone.HEAD)
                .offset(2, -3, 4).rotate(10, 15, 25).scale(0.8);
        check(original.scale() == 1 && original.geometry().equals("test:ornament"));
        check(model.equals(com.gaodynasty.gdynworld.api.script.ScriptModel.load(model.save())));
        reject(() -> original.scale(Double.NaN));
        reject(() -> original.geometry("bad path"));
        System.out.println("PASS ScriptModel immutable transforms, NBT and invalid input");
        var before = Map.of("A.java", "原版", "B.java", "keep", "C.java", "removed");
        var after = Map.of("A.java", "变化", "B.java", "keep");
        var target = ClientManifest.of(after);
        var reverse = new LinkedHashMap<String, String>();
        reverse.put("B.java", "keep");
        reverse.put("A.java", "变化");
        check(target.equals(ClientManifest.of(reverse)));
        reject(() -> new ClientManifest(target.hashes(), "0".repeat(64)));
        reject(() -> ClientManifest.of(Map.of("../A.java", "bad")));
        var delta = new ClientManifest.Incoming(target, 1, before);
        reject(delta::finish); // lost last packet
        delta.accept("A.java", "变化");
        check(delta.finish().equals(after));
        check(new ClientManifest.Incoming(target, 0, after).finish().equals(after));
        check(new ClientManifest.Incoming(ClientManifest.of(Map.of()), 0, before).finish().isEmpty());
        reject(() -> new ClientManifest.Incoming(target, 0, before).finish());
        reject(() -> new ClientManifest.Incoming(target, 0, Map.of()).finish());
        reject(() -> new ClientManifest.Incoming(target, 1, before).accept("A.java", "tampered"));
        reject(() -> new ClientManifest.Incoming(target, 1, before).accept("C.java", "extra"));
        var partial = new ClientManifest.Incoming(target, 2, Map.of());
        partial.accept("A.java", "变化");
        reject(() -> partial.accept("A.java", "变化"));
        var retry = new ClientManifest.Incoming(target, 2, Map.of());
        after.forEach(retry::accept);
        check(retry.finish().equals(after));

        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var offer = new ClientScriptSync.Offer(7, target, 1);
            var data = new ClientScriptSync.Snapshot(7, "A.java", "变化");
            var ack = new ClientScriptSync.Receipt(7, target.version(), 2, 0, ClientScriptSync.State.READY);
            var release = new ClientScriptSync.Release(after, target);
            var first = new ClientScriptSync.Pending(7, release, 0, 100);
            var last = new ClientScriptSync.Pending(9, release, 2, 1900);
            check(!first.expired(999) && first.expired(1000) && first.canRetry());
            check(!last.canRetry() && !last.matches(ack));
            check(first.matches(ack) && !first.needsFullSync(ack));
            check(first.needsFullSync(new ClientScriptSync.Receipt(7, ClientManifest.of(before).version(),
                    2, 0, ClientScriptSync.State.READY)));
            check(!first.needsFullSync(new ClientScriptSync.Receipt(7, "-", 0, 1, ClientScriptSync.State.FAILED)));
            ClientScriptSync.Offer.CODEC.encode(buf, offer);
            ClientScriptSync.Snapshot.STREAM_CODEC.encode(buf, data);
            ClientScriptSync.Receipt.CODEC.encode(buf, ack);
            check(offer.equals(ClientScriptSync.Offer.CODEC.decode(buf)));
            check(data.equals(ClientScriptSync.Snapshot.STREAM_CODEC.decode(buf)));
            check(ack.equals(ClientScriptSync.Receipt.CODEC.decode(buf)));
            check(!buf.isReadable());
        } finally {
            buf.release();
        }

        var parent = ClientSyncCheck.class.getClassLoader();
        var live = new ScriptLibrary(false);
        String code = "public class A { public static String get(){return \"Aa\";} }";
        String edit = code.replace("Aa", "BB");
        check(code.hashCode() == edit.hashCode());
        var local = Files.createTempDirectory(Path.of("build"), "sync-check");
        try {
            Files.writeString(local.resolve("A.java"), code);
            live.reload(local, parent);
            var candidate = live.fork();
            check(candidate.reload(null, parent, Map.of("A.java", edit)).size() == 1);
            check(candidate.newGeneration(parent).loadClass("A").getMethod("get").invoke(null).equals("BB"));
            check(candidate.reload(null, parent, Map.of("A.java", edit)).isEmpty());
            var broken = candidate.fork();
            broken.reload(null, parent, Map.of("A.java", code, "B.java", "class B { oops }"));
            check(!broken.entries().get("server:B").errors.isEmpty());
            check(candidate.newGeneration(parent).loadClass("A").getMethod("get").invoke(null).equals("BB"));
            candidate.reload(null, parent, Map.of());
            check(candidate.entries().isEmpty());
            check(Files.readString(local.resolve("A.java")).equals(code));
            check(live.newGeneration(parent).loadClass("A").getMethod("get").invoke(null).equals("Aa"));
        } finally {
            Files.deleteIfExists(local.resolve("A.java"));
            Files.deleteIfExists(local);
        }
        System.out.println("PASS client manifest, delta, retry, protocol, deletion and isolated compilation");
        generations(parent, true);
        generations(parent, false);
        System.out.println("PASS script generations: only changed scripts and their dependents get new classes (server and client)");
    }

    /** 分代加载：只换改了的和依赖它们的，没改的还是同一个类。 */
    private static void generations(ClassLoader parent, boolean server) throws Exception {
        var lib = new ScriptLibrary(server);
        String a = "public class A { public static String get(){return \"a1\";} }";
        String b = "public class B { public static String get(){return A.get() + \"b\";} }";
        String c = "public class C { public static int n; }";
        lib.reload(null, parent, Map.of("A.java", a, "B.java", b, "C.java", c));
        var l1 = lib.newGeneration(parent);
        check(lib.lastAffected().size() == 3);
        Class<?> a1 = l1.loadClass("A"), b1 = l1.loadClass("B"), c1 = l1.loadClass("C");
        c1.getField("n").setInt(null, 7);

        lib.reload(null, parent, Map.of("A.java", a.replace("a1", "a2"), "B.java", b, "C.java", c));
        var l2 = lib.newGeneration(parent);
        check(lib.lastAffected().equals(java.util.Set.of("server:A", "server:B")));
        check(l2.loadClass("C") == c1 && c1.getField("n").getInt(null) == 7);   // 没改的：同一个类，静态状态还在
        check(l2.loadClass("A") != a1 && l2.loadClass("B") != b1);
        check(l2.loadClass("B").getMethod("get").invoke(null).equals("a2b"));
        check(lib.stale(a1) && lib.stale(b1) && !lib.stale(c1));

        lib.reload(null, parent, Map.of("A.java", a.replace("a1", "a2"), "B.java", b, "C.java", c));
        var l3 = lib.newGeneration(parent);
        check(lib.lastAffected().isEmpty() && l3.loadClass("A") == l2.loadClass("A"));

        lib.reload(null, parent, Map.of("A.java", a.replace("a1", "a2"), "B.java", b));
        lib.newGeneration(parent);
        check(lib.lastAffected().equals(java.util.Set.of("server:C")) && lib.stale(c1));

        lib.forgetLoaded();
        lib.reload(null, parent, Map.of("A.java", a.replace("a1", "a2"), "B.java", b));
        lib.newGeneration(parent);
        check(lib.lastAffected().size() == 2);
    }
}
