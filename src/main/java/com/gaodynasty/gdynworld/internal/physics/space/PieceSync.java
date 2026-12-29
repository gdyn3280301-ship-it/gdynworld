package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.internal.client.physics.ClientPieces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.util.ArrayList;
import java.util.List;

/** 方块片发给客户端：看得见时发一整份，之后只发变了的格子。跟在刚体的包后面发。 */
public final class PieceSync {
    private PieceSync() {}

    public static final class Section {
        private final long at;
        private final PalettedContainer<BlockState> states;
        private volatile byte[] wire;

        public Section(long at,PalettedContainer<BlockState> states) {
            this.at=at;
            this.states=states;
        }
        public long at() { return at; }
        public PalettedContainer<BlockState> states() { return states; }

        // A copied palette is immutable here, but vanilla write() still acquires its
        // thread detector. Never let two connection encoders enter it concurrently.
        public byte[] encoded() {
            byte[] bytes=wire;
            if (bytes!=null) return bytes;
            synchronized (this) {
                if (wire==null) {
                    var buf=new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer(states.getSerializedSize()));
                    try {
                        states.write(buf);
                        bytes=new byte[buf.readableBytes()];
                        buf.readBytes(bytes);
                        wire=bytes;
                    } finally { buf.release(); }
                }
                return wire;
            }
        }
    }

    /** 一格的方块实体，内容是原版同步给客户端的那份。 */
    public record Data(long cell, CompoundTag tag) {}

    public record Event(long cell, Block block, int a, int b) {}

    /** 第 (0,0,0) 格在隐藏世界的哪里，两边一样。 */
    public static BlockPos base(net.minecraft.world.level.LevelHeightAccessor level, int land) {
        return SpaceChunks.base(level, land);
    }

    public static int land(BlockPos at) {
        return SpaceChunks.land(at);
    }

    static void data(ServerLevel level, BlockPos at, long cell, List<Data> out) {
        BlockEntity e = level.getBlockEntity(at);
        if (e == null) return;
        CompoundTag t = e.getUpdateTag(level.registryAccess());
        if (!t.isEmpty()) out.add(new Data(cell, t));
    }

    static Delta delta(Piece p, long[] cells, List<Event> events) {
        int[] states = new int[cells.length];
        List<Data> data = new ArrayList<>(0);
        for (int i = 0; i < cells.length; i++) {
            BlockPos at = p.at(BlockPos.of(cells[i]));
            BlockState s = p.level().getBlockState(at);
            states[i] = Block.getId(s);
            if (s.hasBlockEntity()) data(p.level(), at, cells[i], data);
        }
        return new Delta(p.net, cells, states, data, events);
    }

    private static void data(RegistryFriendlyByteBuf b, List<Data> data) {
        b.writeVarInt(data.size());
        for (Data d : data) {
            b.writeLong(d.cell);
            b.writeNbt(d.tag);
        }
    }

    private static List<Data> data(RegistryFriendlyByteBuf b) {
        List<Data> out = new ArrayList<>();
        for (int n = b.readVarInt(); n > 0; n--) out.add(new Data(b.readLong(), b.readNbt()));
        return out;
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String id) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, id));
    }

    public record Full(int body, int piece, int land, Pose local, String on, @org.jetbrains.annotations.Nullable BlockPos skin, java.util.Set<Block> decorative, List<Section> sections, List<Data> data) implements CustomPacketPayload {
        public static final Type<Full> TYPE = PieceSync.type("piece_full");
        public static final StreamCodec<RegistryFriendlyByteBuf, Full> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.body);
            b.writeVarInt(p.piece);
            b.writeVarInt(p.land);
            b.writeVec3(p.local.position());
            b.writeDouble(p.local.x()).writeDouble(p.local.y()).writeDouble(p.local.z()).writeDouble(p.local.w());
            b.writeUtf(p.on);
            b.writeNullable(p.skin, (x, v) -> x.writeBlockPos(v));
            b.writeVarInt(p.decorative.size());
            for (Block block : p.decorative) b.writeVarInt(BuiltInRegistries.BLOCK.getId(block));
            b.writeVarInt(p.sections.size());
            for (Section s : p.sections) {
                b.writeLong(s.at);
                b.writeBytes(s.encoded());
            }
            PieceSync.data(b, p.data);
        }, b -> {
            int body = b.readVarInt(), piece = b.readVarInt(), land = b.readVarInt();
            var local = new Pose(b.readVec3(), b.readDouble(), b.readDouble(), b.readDouble(), b.readDouble());
            String on = b.readUtf();
            BlockPos skin = b.readNullable(x -> x.readBlockPos());
            int count = b.readVarInt();
            if (count < 0 || count > BuiltInRegistries.BLOCK.size()) throw new IllegalArgumentException("Invalid decorative block count");
            var decorative = new java.util.HashSet<Block>();
            for (int i = 0; i < count; i++) decorative.add(BuiltInRegistries.BLOCK.byId(b.readVarInt()));
            List<Section> list = new ArrayList<>();
            for (int n = b.readVarInt(); n > 0; n--) {
                long at = b.readLong();
                var states = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
                states.read(b);
                list.add(new Section(at, states));
            }
            return new Full(body, piece, land, local, on, skin, java.util.Set.copyOf(decorative), list, PieceSync.data(b));
        });

        @Override public Type<Full> type() {
            return TYPE;
        }
    }

    // Templates live only for one ordered snapshot. Block entity data is never shared.
    public record Page(Full part, boolean first, boolean last, int slot, long at) implements CustomPacketPayload {
        public static final Type<Page> TYPE = PieceSync.type("piece_page");
        public static final StreamCodec<RegistryFriendlyByteBuf,Page> CODEC = StreamCodec.of((b,p) -> {
            b.writeBoolean(p.first);
            b.writeBoolean(p.last);
            b.writeByte(p.slot);
            b.writeLong(p.at);
            Full.CODEC.encode(b,p.part);
        }, b -> {
            boolean first=b.readBoolean(), last=b.readBoolean();
            int slot=b.readByte();
            long at=b.readLong();
            var part=Full.CODEC.decode(b);
            if(slot < -1 || slot >= 32 || part.sections().size()>1)
                throw new IllegalArgumentException("Invalid piece page");
            return new Page(part,first,last,slot,at);
        });
        @Override public Type<Page> type() { return TYPE; }
    }

    public static void handle(Page p, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientPieces.receive(p));
    }

    public record Delta(int piece, long[] cells, int[] states, List<Data> data, List<Event> events) implements CustomPacketPayload {
        public static final Type<Delta> TYPE = PieceSync.type("piece_delta");
        public static final StreamCodec<RegistryFriendlyByteBuf, Delta> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.piece);
            b.writeLongArray(p.cells);
            for (int s : p.states) b.writeVarInt(s);
            PieceSync.data(b, p.data);
            b.writeVarInt(p.events.size());
            for (Event e : p.events) {
                b.writeLong(e.cell);
                b.writeVarInt(BuiltInRegistries.BLOCK.getId(e.block));
                b.writeVarInt(e.a);
                b.writeVarInt(e.b);
            }
        }, b -> {
            int piece = b.readVarInt();
            long[] cells = b.readLongArray();
            int[] states = new int[cells.length];
            for (int i = 0; i < states.length; i++) states[i] = b.readVarInt();
            var data = PieceSync.data(b);
            List<Event> events = new ArrayList<>(0);
            for (int n = b.readVarInt(); n > 0; n--) events.add(new Event(b.readLong(), BuiltInRegistries.BLOCK.byId(b.readVarInt()), b.readVarInt(), b.readVarInt()));
            return new Delta(piece, cells, states, data, events);
        });

        @Override public Type<Delta> type() {
            return TYPE;
        }
    }

    /** 受力弯了多少，只管画面。 */
    public record Bend(int piece, com.gaodynasty.gdynworld.internal.physics.solver.Stress.Bend bend) implements CustomPacketPayload {
        public static final Type<Bend> TYPE = PieceSync.type("piece_bend");
        public static final StreamCodec<RegistryFriendlyByteBuf, Bend> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.piece);
            b.writeVarInt(p.bend.cells());
            b.writeVarIntArray(p.bend.ids());
            b.writeFloat(p.bend.most());
            for (float x : p.bend.turns()) b.writeFloat(x);
        }, b -> {
            int piece = b.readVarInt(), cells = b.readVarInt();
            int[] ids = b.readVarIntArray();
            float most = b.readFloat();
            float[] turns = new float[ids.length * 3];
            for (int i = 0; i < turns.length; i++) turns[i] = b.readFloat();
            return new Bend(piece, new com.gaodynasty.gdynworld.internal.physics.solver.Stress.Bend(cells, ids, turns, most));
        });

        @Override public Type<Bend> type() {
            return TYPE;
        }
    }

    public static void handle(Bend p, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientPieces.receive(p));
    }

    /** 船里的房间各进了多少水。房间两端各找一遍，这里只说哪一头朝上、每间第一格在哪、几格水。 */
    public record Air(int piece, int up, long[] rooms, float[] water) implements CustomPacketPayload {
        public static final Type<Air> TYPE = PieceSync.type("piece_air");
        public static final StreamCodec<RegistryFriendlyByteBuf, Air> CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.piece);
            b.writeByte(p.up);
            b.writeLongArray(p.rooms);
            for (float w : p.water) b.writeFloat(w);
        }, b -> {
            int piece = b.readVarInt(), up = b.readByte();
            long[] rooms = b.readLongArray();
            float[] water = new float[rooms.length];
            for (int i = 0; i < water.length; i++) water[i] = b.readFloat();
            return new Air(piece, up, rooms, water);
        });

        @Override public Type<Air> type() {
            return TYPE;
        }
    }

    public static void handle(Air p, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientPieces.receive(p));
    }

    /** 看不见了，或者没了。 */
    public record Gone(int[] pieces) implements CustomPacketPayload {
        public static final Type<Gone> TYPE = PieceSync.type("piece_gone");
        public static final StreamCodec<RegistryFriendlyByteBuf, Gone> CODEC = StreamCodec.of((b, p) -> b.writeVarIntArray(p.pieces), b -> new Gone(b.readVarIntArray()));

        @Override public Type<Gone> type() {
            return TYPE;
        }
    }

    public static void handle(Full p, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientPieces.receive(p));
    }

    public static void handle(Delta p, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientPieces.receive(p));
    }

    public static void handle(Gone p, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> ClientPieces.receive(p));
    }
}
