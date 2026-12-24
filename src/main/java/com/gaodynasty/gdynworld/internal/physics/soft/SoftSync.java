package com.gaodynasty.gdynworld.internal.physics.soft;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.physics.ClientSofts;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.BitSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 软东西发给客户端：第一次见发全部，之后每两刻发一次点的位置（每个点 6 字节），不动的不发。 */
public final class SoftSync {
    public static final int EVERY = 2;
    private static final double RANGE = 96;

    public interface Shown {
        int net();

        Lattice lattice();

        BlockState block();

        String texture();

        double[] points();

        Vec3 center();

        int torn();

        boolean[] holes();

        /** 从上次问到现在动过没有。 */
        boolean takeMoved();
    }

    private final Map<ServerPlayer, IntOpenHashSet> views = new HashMap<>();
    private final Map<Integer, Integer> rips = new HashMap<>();

    public void tick(ServerLevel level, Collection<? extends Shown> all) {
        if (all.isEmpty() && views.isEmpty()) return;
        if (level.getServer().getTickCount() % EVERY != 0) return;
        views.keySet().removeIf(p -> p.level() != level || p.isRemoved() || p.hasDisconnected());
        Map<Shown, Move> moves = new HashMap<>();
        IntOpenHashSet ripped = new IntOpenHashSet();
        for (Shown s : all) {
            if (s.takeMoved()) moves.put(s, new Move(s.net(), s.points()));
            Integer old = rips.put(s.net(), s.torn());
            if (old != null && old != s.torn()) ripped.add(s.net());
        }
        if (rips.size() > all.size()) rips.keySet().retainAll(new java.util.HashSet<>(all.stream().map(Shown::net).toList()));
        for (ServerPlayer p : level.players()) {
            var known = views.get(p);
            if (known == null && all.isEmpty()) continue;
            if (known == null) views.put(p, known = new IntOpenHashSet());
            var now = new IntOpenHashSet();
            for (Shown s : all) {
                double range = known.contains(s.net()) ? RANGE + 8 : RANGE;
                if (s.center().distanceToSqr(p.position()) > range * range) continue;
                now.add(s.net());
                if (!known.contains(s.net()) || ripped.contains(s.net())) PacketDistributor.sendToPlayer(p, new Add(s.net(), s.lattice(), s.block(), s.texture(), s.holes(), s.points()));
                else if (moves.get(s) instanceof Move m) PacketDistributor.sendToPlayer(p, m);
            }
            var gone = new IntArrayList();
            for (int i : known) if (!now.contains(i)) gone.add(i);
            if (!gone.isEmpty()) PacketDistributor.sendToPlayer(p, new Gone(gone.toIntArray()));
            if (now.isEmpty()) views.remove(p);
            else views.put(p, now);
        }
    }

    // ---- 包 ----

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String name) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, name));
    }

    /** 相对第一个点，精确到 1/256 格。 */
    private static void write(RegistryFriendlyByteBuf b, double[] p) {
        b.writeVarInt(p.length);
        for (int d = 0; d < 3; d++) b.writeDouble(p[d]);
        for (int i = 3; i < p.length; i++) b.writeShort((int) Math.clamp(Math.round((p[i] - p[i % 3]) * 256), -32768, 32767));
    }

    private static double[] read(RegistryFriendlyByteBuf b) {
        int n = b.readVarInt();
        if (n < 3 || n > Lattice.MOST * 3) throw new IllegalArgumentException("Bad soft body: " + n);
        double[] p = new double[n];
        for (int d = 0; d < 3; d++) p[d] = b.readDouble();
        for (int i = 3; i < n; i++) p[i] = p[i % 3] + b.readShort() / 256.0;
        return p;
    }

    public record Add(int id, Lattice lattice, BlockState block, String texture, boolean[] holes, double[] points) implements CustomPacketPayload {
        public static final Type<Add> TYPE = SoftSync.type("soft_add");
        public static final StreamCodec<RegistryFriendlyByteBuf, Add> CODEC = StreamCodec.of((b, a) -> {
            b.writeVarInt(a.id);
            var l = a.lattice;
            b.writeVarInt(l.nx()).writeVarInt(l.ny()).writeVarInt(l.nz());
            b.writeFloat(l.sx()).writeFloat(l.sy()).writeFloat(l.sz());
            b.writeVarInt(Block.getId(a.block));
            b.writeUtf(a.texture);
            var bits = new BitSet();
            for (int i = 0; i < a.holes.length; i++) bits.set(i, a.holes[i]);
            b.writeVarInt(a.holes.length);
            b.writeBitSet(bits);
            write(b, a.points);
        }, b -> {
            int id = b.readVarInt();
            var l = new Lattice(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readFloat(), b.readFloat(), b.readFloat());
            var state = Block.stateById(b.readVarInt());
            String texture = b.readUtf();
            boolean[] holes = new boolean[Math.min(b.readVarInt(), Lattice.MOST * 6)];
            var bits = b.readBitSet();
            for (int i = 0; i < holes.length; i++) holes[i] = bits.get(i);
            return new Add(id, l, state, texture, holes, read(b));
        });

        @Override public Type<Add> type() {
            return TYPE;
        }
    }

    public record Move(int id, double[] points) implements CustomPacketPayload {
        public static final Type<Move> TYPE = SoftSync.type("soft_move");
        public static final StreamCodec<RegistryFriendlyByteBuf, Move> CODEC = StreamCodec.of((b, m) -> {
            b.writeVarInt(m.id);
            write(b, m.points);
        }, b -> new Move(b.readVarInt(), read(b)));

        public Move {
            points = points.clone();   // 单人时包不编码，直接递过去
        }

        @Override public Type<Move> type() {
            return TYPE;
        }
    }

    public record Gone(int[] ids) implements CustomPacketPayload {
        public static final Type<Gone> TYPE = SoftSync.type("soft_gone");
        public static final StreamCodec<RegistryFriendlyByteBuf, Gone> CODEC = StreamCodec.of((b, g) -> b.writeVarIntArray(g.ids), b -> new Gone(b.readVarIntArray()));

        @Override public Type<Gone> type() {
            return TYPE;
        }
    }

    public static void handle(CustomPacketPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientSofts.receive(p));
    }

}
