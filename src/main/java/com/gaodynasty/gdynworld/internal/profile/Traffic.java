package com.gaodynasty.gdynworld.internal.profile;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.channel.local.LocalChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.HandlerNames;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketType;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * 按包类型统计网络流量。开着时才往每条游戏连接的 Netty 管道里插几个处理器，{@link #stop} 拿掉，平时没有任何开销。
 * <p>
 * 字节数是编码后、压缩前的大小（含包编号，不含长度前缀）。发出去的包在拆分之前认类型：捆绑包按里面的每个包算，
 * NeoForge 拆开的大包整个算在原来的类型上。收到的拆分包在这一层还没拼回去，记在 {@code neoforge:split}。
 * 单人的内存连接在 1.21.1 里照样编码，所以也有字节数，只是没有线上总量。
 */
public final class Traffic {
    /**
     * @param server 服务端那一头的连接（单人时两头都在这个进程里，各记各的）
     * @param out    发出去的
     * @param player 服务端才有
     * @param bytes  -1 是量不到（别的模组绕过了编码）
     */
    public record Row(boolean server, boolean out, String type, @Nullable String player, long count, long bytes) {}

    /** {@code wireIn / wireOut}：压缩、加密以后线上真正走的总字节，没有真的网络连接是 -1。 */
    public record Snapshot(double seconds, List<Row> rows, long wireIn, long wireOut) {}

    private static @Nullable Session session;

    private Traffic() {}

    /** 从零开始记；已经在记就重来。 */
    public static synchronized void start() {
        stop();
        session = new Session();
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, SERVER_TICK);
        if (FMLEnvironment.dist.isClient()) ClientSide.start();
    }

    /** 不记了，处理器全部拿掉。记到的数还能用 {@link #snapshot} 读。 */
    public static synchronized void stop() {
        if (session == null || session.ended != 0) return;
        NeoForge.EVENT_BUS.unregister(SERVER_TICK);
        if (FMLEnvironment.dist.isClient()) ClientSide.stop();
        session.end();
    }

    public static synchronized boolean running() {
        return session != null && session.ended == 0;
    }

    /** 到现在为止的（停了就是停下那一刻的），字节多的在前。 */
    public static synchronized Snapshot snapshot() {
        return session == null ? new Snapshot(0, List.of(), -1, -1) : session.snapshot();
    }

    /** 每刻看一眼有没有新连上的、刚进游戏阶段的。 */
    private static final Consumer<ServerTickEvent.Post> SERVER_TICK = e -> serverTick();

    private static synchronized void serverTick() {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !running()) return;
        var all = server.getConnection().getConnections();
        synchronized (all) {
            for (Connection c : all) if (c.getPacketListener() instanceof ServerGamePacketListenerImpl g) session.see(c, g.getPlayer().getScoreboardName(), true);
        }
    }

    private static synchronized void clientTick(Connection c) {
        if (running()) session.see(c, null, false);
    }

    /** 单独一个类，专服上不会加载。 */
    private static final class ClientSide {
        private static final Consumer<ClientTickEvent.Post> TICK = e -> {
            var listener = net.minecraft.client.Minecraft.getInstance().getConnection();
            if (listener != null) clientTick(listener.getConnection());
        };

        static void start() {
            NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, TICK);
        }

        static void stop() {
            NeoForge.EVENT_BUS.unregister(TICK);
        }
    }

    private static final class Session {
        final long began = System.nanoTime();
        volatile long ended;
        final Map<Channel, Link> open = new HashMap<>();
        final List<Link> links = new CopyOnWriteArrayList<>();

        void see(Connection c, @Nullable String player, boolean server) {
            Channel ch = c.channel();
            if (ch == null || !ch.isOpen()) return;
            Link l = open.get(ch);
            if (l == null) {
                open.keySet().removeIf(x -> !x.isOpen());
                open.put(ch, l = new Link(this, player, server, !(ch instanceof LocalChannel)));
                links.add(l);
            }
            if (l.attached) return;
            l.attached = true;
            Link link = l;
            run(ch, () -> link.attach(ch));
        }

        void end() {
            ended = System.nanoTime();
            open.forEach((ch, l) -> run(ch, () -> l.detach(ch)));
            open.clear();
        }

        private static void run(Channel ch, Runnable r) {
            try {
                ch.eventLoop().execute(r);
            } catch (RejectedExecutionException ignored) {   // 正在关
            }
        }

        Snapshot snapshot() {
            var rows = new HashMap<List<Object>, long[]>();
            long in = -1, out = -1;
            for (Link l : links) {
                l.in.forEach((k, c) -> add(rows, l, false, k, c));
                l.out.forEach((k, c) -> add(rows, l, true, k, c));
                if (l.wire) {
                    in = Math.max(0, in) + l.wireIn;
                    out = Math.max(0, out) + l.wireOut;
                }
            }
            var list = new ArrayList<Row>();
            rows.forEach((k, v) -> list.add(new Row((Boolean) k.get(0), (Boolean) k.get(1), (String) k.get(2), k.get(3).equals("") ? null : (String) k.get(3), v[0], v[2] == 0 ? -1 : v[1])));
            list.sort(Comparator.comparingLong(Row::bytes).thenComparingLong(Row::count).reversed());
            return new Snapshot(((ended != 0 ? ended : System.nanoTime()) - began) / 1e9, List.copyOf(list), in, out);
        }

        private static void add(Map<List<Object>, long[]> rows, Link l, boolean out, Object key, Counter c) {
            String type = key instanceof PacketType<?> p ? p.id().toString() : ((CustomPacketPayload.Type<?>) key).id().toString();
            long[] v = rows.computeIfAbsent(List.of(l.server, out, type, l.player == null ? "" : l.player), k -> new long[3]);
            v[0] += c.count;
            v[1] += c.bytes;
            if (c.measured) v[2] = 1;
        }
    }

    /** 只有这条连接的事件线程写，别的线程只读。 */
    private static final class Counter {
        volatile long count, bytes;
        volatile boolean measured;

        void bytes(int n) {
            bytes = bytes + n;
            measured = true;
        }
    }

    /** 一条连接。除了读数，都在它自己的事件线程上。 */
    private static final class Link {
        final Session session;
        final @Nullable String player;
        final boolean server, wire;
        final Map<Object, Counter> in = new ConcurrentHashMap<>(), out = new ConcurrentHashMap<>();
        volatile long wireIn, wireOut;
        volatile boolean attached;
        private ChannelHandler[] mine = {};
        /** 正在编码的包、正在解码的那一帧多大。编码、解码、往下传都是同步的，所以记在这里就行。 */
        private @Nullable Counter writing;
        private int frame = -1;

        Link(Session session, @Nullable String player, boolean server, boolean wire) {
            this.session = session;
            this.player = player;
            this.server = server;
            this.wire = wire;
        }

        void attach(Channel ch) {
            var p = ch.pipeline();
            // 正在换阶段（配置 ↔ 游戏）时编解码器不在，下一刻再试
            if (session.ended != 0 || !ch.isOpen() || p.get(HandlerNames.DECODER) == null || p.get(HandlerNames.ENCODER) == null || p.get(HandlerNames.PACKET_HANDLER) == null) {
                attached = false;
                return;
            }
            var frames = new Frames();
            var packets = new Packets();
            var encoded = new Encoded();
            var sent = new Sent();
            p.addBefore(HandlerNames.DECODER, null, frames);
            p.addAfter(HandlerNames.DECODER, null, packets);   // 在拼捆绑包之前
            p.addBefore(HandlerNames.ENCODER, null, encoded);
            // 发送是从后往前走：在拆开捆绑包之后、NeoForge 拆大包之前
            p.addBefore(p.get(HandlerNames.UNBUNDLER) != null ? HandlerNames.UNBUNDLER : HandlerNames.PACKET_HANDLER, null, sent);
            if (wire) {
                var total = new Wire();
                p.addFirst(total);
                mine = new ChannelHandler[]{frames, packets, encoded, sent, total};
            } else {
                mine = new ChannelHandler[]{frames, packets, encoded, sent};
            }
        }

        void detach(Channel ch) {
            var p = ch.pipeline();
            for (ChannelHandler h : mine) if (p.context(h) != null) p.remove(h);
            mine = new ChannelHandler[0];
            attached = false;
        }

        private static Counter counter(Map<Object, Counter> table, Packet<?> packet) {
            Object key = packet instanceof ClientboundCustomPayloadPacket c ? c.payload().type()
                    : packet instanceof ServerboundCustomPayloadPacket s ? s.payload().type() : packet.type();
            Counter c = table.get(key);
            if (c == null) table.put(key, c = new Counter());
            c.count = c.count + 1;
            return c;
        }

        /** 解压好的一帧，正好是一个包。 */
        private final class Frames extends ChannelDuplexHandler {
            @Override
            public void channelRead(ChannelHandlerContext ctx, Object msg) {
                frame = msg instanceof ByteBuf b ? b.readableBytes() : -1;
                ctx.fireChannelRead(msg);
                frame = -1;
            }
        }

        private final class Packets extends ChannelDuplexHandler {
            @Override
            public void channelRead(ChannelHandlerContext ctx, Object msg) {
                boolean last = false;
                if (msg instanceof Packet<?> packet) {
                    Counter c = counter(in, packet);
                    if (frame >= 0) c.bytes(frame);
                    frame = -1;
                    last = packet.isTerminal();
                }
                ctx.fireChannelRead(msg);
                if (last) detach(ctx.channel());   // 要换阶段了，位置会乱，回到游戏阶段再插
            }
        }

        private final class Encoded extends ChannelDuplexHandler {
            @Override
            public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                if (writing != null && msg instanceof ByteBuf b) writing.bytes(b.readableBytes());
                ctx.write(msg, promise);
            }
        }

        private final class Sent extends ChannelDuplexHandler {
            @Override
            public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                if (!(msg instanceof Packet<?> packet)) {
                    ctx.write(msg, promise);
                    return;
                }
                boolean last = packet.isTerminal();
                Counter before = writing;
                writing = counter(out, packet);
                try {
                    ctx.write(msg, promise);
                } finally {
                    writing = before;
                }
                if (last) detach(ctx.channel());
            }
        }

        private final class Wire extends ChannelDuplexHandler {
            @Override
            public void channelRead(ChannelHandlerContext ctx, Object msg) {
                if (msg instanceof ByteBuf b) wireIn = wireIn + b.readableBytes();
                ctx.fireChannelRead(msg);
            }

            @Override
            public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                if (msg instanceof ByteBuf b) wireOut = wireOut + b.readableBytes();
                ctx.write(msg, promise);
            }
        }
    }
}
