package com.gaodynasty.gdynworld.internal.client.uikit;

import com.gaodynasty.gdynworld.api.ui.Synced;
import com.gaodynasty.gdynworld.api.ui.UiAction;
import com.gaodynasty.gdynworld.api.ui.UiSession;
import com.gaodynasty.gdynworld.api.ui.UiSession.Reason;
import com.gaodynasty.gdynworld.internal.uikit.net.SessionPackets;
import com.gaodynasty.gdynworld.internal.uikit.net.SessionTable;
import com.gaodynasty.gdynworld.internal.uikit.net.SessionValues;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 界面会话离线检查：两头直接接起来，每个包都真的编码解码一遍。 */
final class SessionCheck {
    interface Out { void check(String name, boolean ok, String why); }

    static class Shop extends UiSession {
        final Synced<Integer> money = synced(100);
        final Synced<Double> volume = synced(0.5);
        final Synced<List<String>> goods = synced(List.of("apple"));
        final Synced<String> note = synced("");
        final List<String> did = new ArrayList<>();
        boolean valid = true;
        Reason closed;

        Shop(String view) { super(view); }

        @UiAction public void buy(ServerPlayer who, String id, int count) {
            did.add(id + "x" + count);
            money.set(money.get() - count);
        }

        @UiAction public void volume(ServerPlayer who, double v) { if (v <= 0.8) volume.set(v); }
        @UiAction public void crash(ServerPlayer who) { throw new IllegalStateException("crash on purpose"); }
        public void secret(ServerPlayer who) { did.add("secret"); }
        @Override protected boolean stillValid(ServerPlayer who) { return valid; }
        @Override protected void onClose(ServerPlayer who, Reason reason) { closed = reason; }
    }

    static class Twice extends UiSession {
        Twice() { super("t:twice"); }
        @UiAction public void a(ServerPlayer who) {}
        @UiAction public void a(ServerPlayer who, int x) {}
    }

    static class Lost extends UiSession {
        Lost() { super("t:lost"); synced(1).get(); }
        @UiAction public void a(String notPlayer) {}
    }

    static class Big extends UiSession {
        final Synced<List<String>> a = synced(List.of()), b = synced(List.of());
        Big() { super("t:big"); }
    }

    private static long now = 1;

    /** 一个玩家那头：收到的包、手里的连线。 */
    static final class End {
        final UUID id = UUID.randomUUID();
        final List<CustomPacketPayload> got = new ArrayList<>();
        final SessionTable table;
        SessionLink link;
        int refused, sent;

        End(SessionTable table) { this.table = table; }

        void receive(CustomPacketPayload p) {
            got.add(p);
            switch (p) {
                case SessionPackets.Open o -> link = new SessionLink(round(SessionPackets.Open.CODEC, o), this::send, () -> refused++);
                case SessionPackets.Delta d -> { if (link != null && link.id() == d.id()) link.delta(round(SessionPackets.Delta.CODEC, d)); }
                case SessionPackets.Close c -> { if (link != null && link.id() == c.id()) link.end(); }
                default -> throw new IllegalStateException();
            }
        }

        void send(CustomPacketPayload p) {
            sent++;
            if (p instanceof SessionPackets.Action a) table.action(id, round(SessionPackets.Action.CODEC, a));
        }

        boolean open(UiSession s) { return table.open(id, null, s, this::receive); }
        Reason lastClose() { return got.getLast() instanceof SessionPackets.Close c ? c.reason() : null; }
        long deltas() { return got.stream().filter(p -> p instanceof SessionPackets.Delta).count(); }
    }

    private static <T> T round(StreamCodec<FriendlyByteBuf, T> codec, T p) {
        var b = new FriendlyByteBuf(Unpooled.buffer());
        codec.encode(b, p);
        T out = codec.decode(b);
        if (b.isReadable() || !out.equals(p)) throw new IllegalStateException("codec changed " + p + " to " + out);
        return out;
    }

    private static boolean fails(Runnable r) {
        try {
            r.run();
            return false;
        } catch (RuntimeException e) {
            return true;
        }
    }

    static void run(Out o) {
        var t = new SessionTable(() -> now);
        End a = new End(t), b = new End(t);
        Shop shop = new Shop("t:shop"), other = new Shop("t:shop");
        a.open(shop);
        b.open(other);
        o.check("session-open", a.link.value("money", 0).peek() == 100 && a.link.value("goods", List.of()).peek().equals(List.of("apple")), "values");
        t.tick();
        o.check("session-quiet", a.deltas() == 0, "sent without change");

        shop.money.set(5);
        shop.money.set(6);
        shop.money.set(7);
        t.tick();
        t.tick();
        o.check("session-delta-once", a.deltas() == 1 && a.link.value("money", 0).peek() == 7, a.deltas() + " deltas");
        o.check("session-isolated", b.deltas() == 0 && b.link.value("money", 0).peek() == 100, "other player changed");

        a.link.send("buy", "apple", 2);
        o.check("session-busy", a.link.busy("buy") && !a.link.busy("volume"), "busy");
        a.link.tick(4);
        t.tick();
        o.check("session-action", shop.did.equals(List.of("applex2")) && a.link.value("money", 0).peek() == 5 && !a.link.busy("buy"), shop.did.toString());

        // 伪造
        int id = a.link.id();
        t.action(b.id, new SessionPackets.Action(id, 99, "buy", List.of("x", 1)));
        t.closed(b.id, new SessionPackets.Close(id, Reason.NORMAL));
        o.check("session-stolen-id", shop.did.size() == 1 && shop.isOpen(), "another player used it");
        t.action(a.id, new SessionPackets.Action(12345, 1, "buy", List.of("x", 1)));
        t.action(a.id, new SessionPackets.Action(id, 1, "buy", List.of("x", 1)));
        o.check("session-replay", shop.did.size() == 1, "old number ran again");
        a.link.send("secret");
        a.link.send("toString");
        a.link.send("buy", "x", 1L);
        a.link.send("buy", "x");
        a.link.tick(9);
        t.tick();
        o.check("session-undeclared", shop.did.size() == 1 && shop.isOpen() && !a.link.busy("secret"), shop.did.toString());

        // 大小
        o.check("session-too-long", !a.link.send("buy", "字".repeat(700), 1) && a.refused == 1, "2100 bytes went out");
        o.check("session-too-many", !a.link.send("buy", "x".repeat(2000), "x".repeat(2000), "x".repeat(200)) && a.refused == 2, "over 4 KB went out");
        o.check("session-nan", !a.link.send("volume", Double.NaN) && !a.link.send("volume", Double.POSITIVE_INFINITY) && fails(() -> shop.volume.set(Double.NaN)), "NaN");
        o.check("session-decode-nan", fails(() -> round(SessionPackets.Action.CODEC, new SessionPackets.Action(1, 1, "v", List.of(Double.NaN)))), "NaN decoded");
        o.check("session-decode-long", fails(() -> round(SessionPackets.Action.CODEC, new SessionPackets.Action(1, 1, "v", List.of("x".repeat(3000))))), "long text decoded");
        o.check("session-decode-args", fails(() -> round(SessionPackets.Action.CODEC, new SessionPackets.Action(1, 1, "v", List.of(1, 1, 1, 1, 1, 1, 1, 1, 1)))), "9 args decoded");
        o.check("session-decode-junk", fails(() -> {
            var buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(new byte[]{1, 1, 1, 'a', 1, 6, (byte) 0xFF, (byte) 0xFF, 3}));
            SessionPackets.Action.CODEC.decode(buf);
        }), "junk decoded");
        var big = new Big();
        new End(t).open(big);
        List<String> half = java.util.Collections.nCopies(80, "x".repeat(200));
        big.a.set(half);
        o.check("session-total", fails(() -> big.b.set(java.util.Collections.nCopies(90, "x".repeat(200)))) && big.b.get().isEmpty(), "over 32 KB accepted");
        big.a.set(List.of());
        big.b.set(half);
        o.check("session-total-back", big.b.get().size() == 80, "size not given back");
        List<String> mutable = new ArrayList<>(List.of("a"));
        shop.goods.set(mutable);
        mutable.add("b");
        o.check("session-list-copy", shop.goods.get().size() == 1, "kept the caller's list");
        o.check("session-type", fails(() -> a.link.value("money", 0.0)), "Double read of an Integer");

        // 拖滑块：旧值不会拽回去，没接受的变回服务端的
        var v = a.link.edit("volume", "volume", 0.0);
        v.set(0.6);
        v.set(0.7);
        int before = a.sent;
        a.link.tick(4);
        o.check("session-edit-latest", a.sent == before + 1 && shop.volume.get() == 0.7, "sent " + (a.sent - before));
        v.set(0.75);
        t.tick();   // 0.7 的回音到了，手上已经是 0.75
        o.check("session-edit-keeps", v.peek() == 0.75, "pulled back to " + v.peek());
        a.link.tick(4);
        v.set(0.95);
        a.link.tick(4);
        t.tick();
        o.check("session-edit-refused", v.peek() == 0.75, "stays at " + v.peek());

        // 速率
        now += 10_000_000_000L;
        int ran = shop.did.size();
        for (int i = 0; i < 60; i++) t.action(a.id, new SessionPackets.Action(id, 1000 + i, "buy", List.of("spam", 0)));
        o.check("session-rate", shop.did.size() - ran == 24, "ran " + (shop.did.size() - ran));
        t.tick();
        o.check("session-rate-ack", ((SessionPackets.Delta) a.got.getLast()).ack() == 1059, "ack stuck");
        now += 1_000_000_000L;
        t.action(a.id, new SessionPackets.Action(id, 2000, "buy", List.of("later", 0)));
        o.check("session-rate-recovers", shop.did.getLast().equals("laterx0"), "still blocked");

        // 关
        var again = new Shop("t:shop");
        a.open(again);
        o.check("session-replaced", shop.closed == Reason.REPLACED && !shop.isOpen() && again.isOpen() && other.isOpen(), "" + shop.closed);
        t.action(a.id, new SessionPackets.Action(id, 3000, "buy", List.of("late", 1)));
        o.check("session-late", !shop.did.getLast().equals("latex1"), "closed session ran");
        again.valid = false;
        for (int i = 0; i < 10; i++) t.tick();
        o.check("session-invalid", again.closed == Reason.TOO_FAR && a.lastClose() == Reason.TOO_FAR && !a.link.isOpen(), "" + again.closed);
        var boom = new Shop("t:boom");
        a.open(boom);
        a.link.send("crash");
        a.link.tick(4);
        o.check("session-crash", boom.closed == Reason.ERROR && a.lastClose() == Reason.ERROR && other.isOpen(), "" + boom.closed);
        o.check("session-reuse", fails(() -> a.open(boom)), "opened the same object twice");
        o.check("session-bad-shape", fails(() -> a.open(new Twice())) && fails(() -> a.open(new Lost())), "accepted");
        int opened = 0;
        for (int i = 0; i < 12; i++) if (a.open(new Shop("t:many" + i))) opened++;
        o.check("session-limit", opened == 8, "opened " + opened);
        t.purge(c -> c == Shop.class);
        o.check("session-purge", other.closed == Reason.SCRIPT_RELOAD && b.lastClose() == Reason.SCRIPT_RELOAD, "" + other.closed);
        a.open(new Shop("t:x"));
        a.open(new Shop("t:y"));
        int told = a.got.size();
        t.left(a.id);
        o.check("session-left", t.count() == 1 && a.got.size() == told, t.count() + " left");
    }
}
