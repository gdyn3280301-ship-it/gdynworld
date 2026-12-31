package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import com.gaodynasty.gdynworld.internal.physics.space.PieceSync;
import com.gaodynasty.gdynworld.internal.physics.damage.WearPayload;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 刚体发给客户端：每个玩家每刻最多一个包，装下这一刻动了的。每个 17～20 字节；远的发得稀，睡着的不发。
 * 只发姿态和外观，力和速度留在服务端。
 */
public final class BodySync {
    private SyncActivity activity;
    private final java.util.BitSet dirty = new java.util.BitSet();
    private final java.util.BitSet airDirty = new java.util.BitSet();
    // Piece order is contiguous per body. A sparse viewer only needs its own ranges.
    private final it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap pieceRanges =
            new it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap();
    private final Int2IntOpenHashMap pieceOwner = new Int2IntOpenHashMap();
    private final java.util.BitSet selectedPieces = new java.util.BitSet();
    private final it.unimi.dsi.fastutil.ints.IntArrayList removedPieces = new it.unimi.dsi.fastutil.ints.IntArrayList();

    private void clearPieces() {
        pieceRanges.clear();
        pieceOwner.clear();
        for (Piece p:framePieces) p.trackChanges(0,null,null);
        framePieces.clear();
        dirty.clear();
        airDirty.clear();
    }
    private final List<Piece> framePieces = new ArrayList<>();
    private PieceSync.Delta[] deltas = new PieceSync.Delta[0];
    private PieceSync.Bend[] bends = new PieceSync.Bend[0];
    private PieceSync.Air[] airs = new PieceSync.Air[0];
    private WearPayload[] worn = new WearPayload[0];
    private final it.unimi.dsi.fastutil.ints.IntArrayList changedPieces = new it.unimi.dsi.fastutil.ints.IntArrayList();
    /** 大的多远都看得见，小碎块走近了才发。一格的方块 96 格，在屏幕上还剩八个像素左右。 */
    private static final double NEAREST = 48, FARTHEST = 512, PER_RADIUS = 110;
    /** 这么大的不管视距：开着远景时，地形外面的船也看得见。 */
    private static final double BIG = 6;

    /** 离多远以内要发，{@code view} 是服务器视距（格）。 */
    static double reach(double radius, double view) {
        double r = Math.clamp(radius * PER_RADIUS, NEAREST, FARTHEST);
        return (radius >= BIG ? r : Math.min(r, Math.max(view, 64))) + radius;
    }

    /** 玩家手上有哪些：编号 → 上次发的服务器刻。 */
    private static final int[] NO_IDS=new int[0];
    private final Map<ServerPlayer, Int2IntOpenHashMap> views = new HashMap<>();

    /** 玩家手上有哪些方块片。 */
    private final Map<ServerPlayer, it.unimi.dsi.fastutil.ints.IntOpenHashSet> blocks = new HashMap<>();

    /** 方块片跟在刚体后面：新看见的发一整份，变了的发变的那几格。 */
    private final Map<ServerPlayer,PieceStream> streams = new HashMap<>();

    private void pieces(ServerLevel level, Collection<? extends Shown> bodies) {
        var all = framePieces;
        boolean changedTopology=activity==null || activity.rebuildPieces;
        if (changedTopology) {
            clearPieces();
            for (Shown s:bodies) if (s instanceof BodyBase b) {
                var parts=b.pieces();
                if (activity!=null && !parts.isEmpty())
                    pieceRanges.put(b.net, ((long)all.size()<<32) | (all.size()+parts.size()));
                for (int i=0;i<parts.size();i++) {
                    Piece piece=parts.get(i);
                    if (activity!=null) {
                        pieceOwner.put(piece.net,b.net);
                        piece.trackChanges(all.size(),dirty,airDirty);
                    }
                    all.add(piece);
                }
            }
            dirty.set(0,all.size());
            airDirty.set(0,all.size());
        }
        streams.keySet().retainAll(views.keySet());
        blocks.keySet().removeIf(p -> !views.containsKey(p));
        if (all.isEmpty()) {
            for(var e:blocks.entrySet()) if(!e.getValue().isEmpty())
                PacketDistributor.sendToPlayer(e.getKey(),new com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Gone(e.getValue().toIntArray()));
            streams.clear();
            blocks.clear();
            return;
        }
        if (deltas.length < all.size()) {
            int n = Math.max(all.size(), deltas.length * 2);
            deltas = new PieceSync.Delta[n];
            bends = new PieceSync.Bend[n];
            airs = new PieceSync.Air[n];
            worn = new WearPayload[n];
        }
        java.util.IdentityHashMap<Piece, PieceSync.Full> shared = null;
        boolean sendAir = level.getServer().getTickCount() % 4 == 0;
        if (sendAir) { dirty.or(airDirty); airDirty.clear(); }
        for (int i=dirty.nextSetBit(0); i>=0 && i<all.size(); i=dirty.nextSetBit(i+1)) {
            dirty.clear(i);
            Piece piece = all.get(i);
            if (!piece.body().visible()) continue;
            var delta = piece.delta();
            var bend = piece.bending();
            var wear = piece.worn(false);
            var air = sendAir ? piece.air.delta() : null;
            if (delta == null && bend == null && wear == null && air == null) continue;
            changedPieces.add(i);
            deltas[i] = delta;
            bends[i] = bend;
            worn[i] = wear;
            airs[i] = air;
        }
        for (var e : views.entrySet()) {
            var stream=streams.computeIfAbsent(e.getKey(),k -> new PieceStream());
            var had = blocks.computeIfAbsent(e.getKey(), k -> new it.unimi.dsi.fastutil.ints.IntOpenHashSet());
            var viewer = activity == null ? null : activity.viewers.get(e.getKey());
            boolean scan = changedTopology || viewer == null || viewer.membership;
            int seen=0;
            var known = e.getValue();
            boolean sparse = scan && activity!=null && known.size() < pieceRanges.size()/2;
            if (sparse) {
                selectedPieces.clear();
                var keys = known.keySet().iterator();
                while (keys.hasNext()) {
                    long range = pieceRanges.get(keys.nextInt());
                    if (range != 0) selectedPieces.set((int)(range >>> 32), (int)range);
                }
            }
            int size = scan ? all.size() : changedPieces.size();
            for (int slot = sparse ? selectedPieces.nextSetBit(0) : 0; slot>=0 && slot<size;
                    slot = sparse ? selectedPieces.nextSetBit(slot+1) : slot+1) {
                int i = scan ? slot : changedPieces.getInt(slot);
                var p = all.get(i);
                if (!sparse && !known.containsKey(p.body().net)) continue;
                seen++;
                boolean fresh=had.add(p.net);
                if (fresh) stream.offer(p);
                if (stream.waiting(p.net)) continue;
                if (deltas[i] != null) PacketDistributor.sendToPlayer(e.getKey(), deltas[i]);
                if (stream.sending(p.net)) continue;
                var bend = bends[i];
                if (bend != null) PacketDistributor.sendToPlayer(e.getKey(), bend);
                var wear = worn[i];
                if (wear != null) PacketDistributor.sendToPlayer(e.getKey(), wear);
                var air = airs[i];
                if (air != null) PacketDistributor.sendToPlayer(e.getKey(), air);
            }
            if (scan && seen<had.size() && activity!=null) {
                removedPieces.clear();
                var ids = had.iterator();
                while (ids.hasNext()) {
                    int id = ids.nextInt();
                    if (pieceOwner.containsKey(id) && known.containsKey(pieceOwner.get(id))) continue;
                    ids.remove();
                    stream.cancel(id);
                    removedPieces.add(id);
                }
                if (!removedPieces.isEmpty()) PacketDistributor.sendToPlayer(e.getKey(),
                        new PieceSync.Gone(removedPieces.toIntArray()));
            } else if(scan && seen<had.size()) {
                var now=new it.unimi.dsi.fastutil.ints.IntOpenHashSet(seen);
                for(var piece:all) if(e.getValue().containsKey(piece.body().net)) now.add(piece.net);
                had.removeAll((it.unimi.dsi.fastutil.ints.IntCollection)now);
                for (int id : had) stream.cancel(id);
                if(!had.isEmpty()) PacketDistributor.sendToPlayer(e.getKey(),
                        new com.gaodynasty.gdynworld.internal.physics.space.PieceSync.Gone(had.toIntArray()));
                blocks.put(e.getKey(),now);
            }
            if (stream.busy()) {
                if (shared==null) shared=new java.util.IdentityHashMap<>();
                stream.send(e.getKey(),shared);
            }
        }
    }

    public void tick(ServerLevel level, Collection<? extends Shown> bodies) {
        if (bodies.isEmpty() && views.isEmpty() && blocks.isEmpty()) return;
        if (bodies.isEmpty() || level.players().isEmpty()
                || !com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization()) activity = null;
        else if (activity == null) activity = new SyncActivity();
        try {
            send(level, bodies);
            pieces(level, bodies);
        } catch (RuntimeException | Error failure) {
            // A partially delivered frame cannot be used as a visibility baseline.
            activity = null;
            throw failure;
        } finally {
            if (activity != null) activity.endFrame();
            if (activity==null) clearPieces();
            for (int slot = 0; slot < changedPieces.size(); slot++) {
                int i = changedPieces.getInt(slot);
                deltas[i] = null;
                bends[i] = null;
                worn[i] = null;
                airs[i] = null;
            }
            changedPieces.clear();
        }
        if(bodies.isEmpty()) views.clear();
    }

    private void send(ServerLevel level, Collection<? extends Shown> bodies) {
        int now = level.getServer().getTickCount();
        views.keySet().removeIf(p -> p.level() != level || p.isRemoved() || p.hasDisconnected());
        boolean reset = activity == null || activity.prepare(bodies, now);
        if (activity != null) activity.viewers.keySet().retainAll(views.keySet());
        double view = level.getServer().getPlayerList().getViewDistance() * 16;
        for (ServerPlayer p : level.players()) {
            var known = views.get(p);
            if (known == null) {
                if (bodies.isEmpty()) continue;
                views.put(p, known = new Int2IntOpenHashMap());
            }
            var viewer = activity == null ? null : activity.viewers.computeIfAbsent(p, k -> new SyncActivity.Viewer());
            boolean full = viewer == null || viewer.full(p, view, reset);
            it.unimi.dsi.fastutil.ints.IntArrayList exits = null;
            List<Add> adds = null;
            List<Shown> moves = null;
            List<Dented> dents = null;
            int seen = 0;
            Collection<? extends Shown> candidates = !full ? activity.incremental(viewer)
                    : activity != null && level.players().size() > 1 ? activity.candidates(bodies, p, view) : bodies;
            double px = p.getX(), pz = p.getZ();
            for (Shown b : candidates) {
                int last = known.getOrDefault(b.net, -1);
                boolean had = last != -1;
                double dx = b.x - px, dz = b.z - pz, d = dx * dx + dz * dz, far = reach(b.radius, view) + (had ? 16 : 0);
                if (!b.visible() || d > far * far) {
                    if (!full && had) {
                        if (exits == null) exits = new it.unimi.dsi.fastutil.ints.IntArrayList();
                        exits.add(b.net);
                    }
                    continue;
                }
                seen++;
                if (!had || b.dressed > last) {
                    if(adds==null) adds=new ArrayList<>();
                    adds.add(new Add(b.net, b.shape, b.block, b.model, b.pose(), b.solid(), b.looks, b.looked, b.digList, b.digged, b.cells(), b.rules(), b.dents, b.still(), b.loose()));
                } else {
                    if (b.dented == now) (dents == null ? dents = new ArrayList<>() : dents).add(new Dented(b.net, b.dents));
                    int every = d < 48 * 48 ? 1 : d < 96 * 96 ? 2 : 4;
                    if (b.moved <= last) continue;
                    if (every > 1 && (now + b.net) % every != 0) {
                        // Retry the last pose even when the body goes to sleep before its send slot.
                        if (viewer != null) viewer.deferred.set(b.syncSlot);
                        continue;
                    }
                    if(moves==null) moves=new ArrayList<>();
                    moves.add(b);
                }
                known.put(b.net, now);
            }
            int[] gone = NO_IDS;
            if (exits != null) {
                gone = exits.toIntArray();
                for (int i : gone) known.remove(i);
            } else if (full && seen < known.size()) {
                var keep = new it.unimi.dsi.fastutil.ints.IntOpenHashSet(seen);
                for (Shown b : candidates) {
                    double dx = b.x - px, dz = b.z - pz, far = reach(b.radius, view) + 16;
                    if (b.visible() && dx * dx + dz * dz <= far * far) keep.add(b.net);
                }
                gone = known.keySet().intStream().filter(i -> !keep.contains(i)).toArray();
                for (int i : gone) known.remove(i);
            }
            if (viewer != null) viewer.membership = adds != null || gone.length != 0;
            if (adds==null && moves==null && gone.length==0 && dents==null) continue;
            int[] ids=moves==null ? NO_IDS : new int[moves.size()];
            double[] poses = new double[ids.length * 7];
            for (int i = 0; i < ids.length; i++) {
                Shown b = moves.get(i);
                ids[i]=b.net;
                poses[i * 7] = b.x; poses[i * 7 + 1] = b.y; poses[i * 7 + 2] = b.z;
                poses[i * 7 + 3] = b.qx; poses[i * 7 + 4] = b.qy; poses[i * 7 + 5] = b.qz; poses[i * 7 + 6] = b.qw;
            }
            PacketDistributor.sendToPlayer(p, new Payload(level.dimension().location(), now, p.blockPosition(), gone, adds==null ? List.of() : adds, dents == null ? List.of() : dents, ids, poses));
        }
    }

    public record Add(int id, Colliders.Shape shape, @Nullable BlockState block, @Nullable ScriptModel model, Colliders.Pose pose, boolean solid,
                      List<PartLook> looks, byte[] looked, List<PartDig> digs, byte[] digged, int[] cells, BuildRules rules, float[] dents, boolean still, float loose) {}

    /** 撞出了新的坑：整份换掉。 */
    public record Dented(int id, float[] dents) {}

    /** {@code poses} 每个 7 个数：位置和四元数。 */
    public record Payload(ResourceLocation dimension, int time, BlockPos origin, int[] gone, List<Add> adds, List<Dented> dents, int[] ids, double[] poses)
            implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.parse("gdynworld:bodies"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> CODEC = StreamCodec.of((b, p) -> p.write(b), Payload::read);
        /** 位置精度 1/4096 格，相对玩家 ±2048 格。 */
        private static final double UNIT = 4096;
        private static final int LIMIT = (1 << 23) - 1;

        @Override public Type<Payload> type() {
            return TYPE;
        }

        private void write(RegistryFriendlyByteBuf b) {
            b.writeResourceLocation(dimension);
            b.writeVarInt(time);
            b.writeBlockPos(origin);
            b.writeVarIntArray(gone);
            b.writeVarInt(adds.size());
            for (Add a : adds) {
                b.writeVarInt(a.id);
                b.writeByte((a.block != null ? 1 : a.model != null ? 2 : 0) | (a.solid ? 4 : 0) | (a.still ? 8 : 0));
                if (a.block != null) b.writeVarInt(Block.getId(a.block));
                else if (a.model != null) b.writeNbt(a.model.save());
                pose(b, a.pose);
                b.writeVarInt(a.shape.boxes().size());
                for (var box : a.shape.boxes()) {
                    pose(b, box.local());
                    com.gaodynasty.gdynworld.internal.physics.Forms.write(b, box);
                }
                b.writeVarInt(a.looks.size());
                for (PartLook l : a.looks) l.write(b);
                if (!a.looks.isEmpty()) b.writeByteArray(a.looked);
                b.writeVarInt(a.digs.size());
                for (PartDig d : a.digs) d.write(b);
                if (!a.digs.isEmpty()) b.writeByteArray(a.digged);
                b.writeVarIntArray(a.cells);
                a.rules.write(b);
                Dents.write(b, a.dents);
                b.writeFloat(a.loose);
            }
            b.writeVarInt(dents.size());
            for (Dented d : dents) {
                b.writeVarInt(d.id);
                Dents.write(b, d.dents);
            }
            b.writeVarInt(ids.length);
            for (int i = 0; i < ids.length; i++) {
                b.writeVarInt(ids[i]);
                b.writeMedium(fix(poses[i * 7] - origin.getX()));
                b.writeMedium(fix(poses[i * 7 + 1] - origin.getY()));
                b.writeMedium(fix(poses[i * 7 + 2] - origin.getZ()));
                b.writeLong(pack(poses, i * 7 + 3));
            }
        }

        private static int fix(double v) {
            return (int) Math.max(-LIMIT, Math.min(LIMIT, Math.round(v * UNIT)));
        }

        /** 四元数：最大的一个不发（由其余三个算出），其余各 20 位。 */
        private static long pack(double[] q, int o) {
            int m = 0;
            for (int i = 1; i < 4; i++) if (Math.abs(q[o + i]) > Math.abs(q[o + m])) m = i;
            double s = q[o + m] < 0 ? -1 : 1;
            long out = m;
            for (int i = 0; i < 4; i++) if (i != m) out = out << 20 | Math.round((s * q[o + i] / Math.sqrt(0.5) + 1) * 0.5 * 0xFFFFF) & 0xFFFFF;
            return out;
        }

        private static void unpack(long v, double[] q, int o) {
            int m = (int) (v >>> 60) & 3;
            double sum = 0;
            for (int i = 3; i >= 0; i--) {
                if (i == m) continue;
                double d = ((v & 0xFFFFF) / (double) 0xFFFFF * 2 - 1) * Math.sqrt(0.5);
                v >>>= 20;
                q[o + i] = d;
                sum += d * d;
            }
            q[o + m] = Math.sqrt(Math.max(0, 1 - sum));
        }

        private static void pose(RegistryFriendlyByteBuf b, Colliders.Pose p) {
            b.writeVec3(p.position());
            b.writeFloat((float) p.x()).writeFloat((float) p.y()).writeFloat((float) p.z()).writeFloat((float) p.w());
        }

        private static Colliders.Pose pose(RegistryFriendlyByteBuf b) {
            return new Colliders.Pose(b.readVec3(), b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat());
        }

        private static Payload read(RegistryFriendlyByteBuf b) {
            var dim = b.readResourceLocation();
            int time = b.readVarInt();
            var origin = b.readBlockPos();
            int[] gone = b.readVarIntArray();
            List<Add> adds = new ArrayList<>();
            for (int n = b.readVarInt(); n > 0; n--) {
                int id = b.readVarInt(), flags = b.readByte(), kind = flags & 3;
                BlockState block = kind == 1 ? Block.stateById(b.readVarInt()) : null;
                ScriptModel model = kind == 2 ? ScriptModel.load(b.readNbt()) : null;
                var pose = pose(b);
                List<Colliders.Box> boxes = new ArrayList<>();
                for (int k = b.readVarInt(); k > 0; k--) boxes.add(com.gaodynasty.gdynworld.internal.physics.Forms.read(b, pose(b)));
                List<PartLook> looks = new ArrayList<>(0);
                for (int k = b.readVarInt(); k > 0; k--) looks.add(PartLook.read(b));
                byte[] looked = looks.isEmpty() ? new byte[boxes.size()] : b.readByteArray();
                List<PartDig> digs = new ArrayList<>(0);
                for (int k = b.readVarInt(); k > 0; k--) digs.add(PartDig.read(b));
                byte[] digged = digs.isEmpty() ? new byte[boxes.size()] : b.readByteArray();
                int[] cells = b.readVarIntArray();
                adds.add(new Add(id, new Colliders.Shape(boxes, List.of()), block, model, pose, (flags & 4) != 0, looks, looked, digs, digged, cells, BuildRules.read(b), Dents.read(b), (flags & 8) != 0, b.readFloat()));
            }
            List<Dented> dents = new ArrayList<>(0);
            for (int k = b.readVarInt(); k > 0; k--) dents.add(new Dented(b.readVarInt(), Dents.read(b)));
            int n = b.readVarInt();
            if (n < 0 || n > b.readableBytes() / 18) throw new IllegalArgumentException("Invalid body count");
            int[] ids = new int[n];
            double[] poses = new double[n * 7];
            for (int i = 0; i < n; i++) {
                ids[i] = b.readVarInt();
                poses[i * 7] = b.readMedium() / UNIT + origin.getX();
                poses[i * 7 + 1] = b.readMedium() / UNIT + origin.getY();
                poses[i * 7 + 2] = b.readMedium() / UNIT + origin.getZ();
                unpack(b.readLong(), poses, i * 7 + 3);
            }
            return new Payload(dim, time, origin, gone, adds, dents, ids, poses);
        }

        public static void handle(Payload p, IPayloadContext ctx) {
            ctx.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.physics.ClientBodies.receive(p));
        }
    }
}
