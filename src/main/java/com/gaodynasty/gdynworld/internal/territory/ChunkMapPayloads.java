package com.gaodynasty.gdynworld.internal.territory;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The chunk view's data: the client asks for the chunks around its camera, the server answers their territory. */
public final class ChunkMapPayloads {
    public static final int MAX_RADIUS = 12;

    private ChunkMapPayloads() {}

    /** Client → server: territory of the chunks within {@code radius} of this chunk. */
    public record Request(int chunkX, int chunkZ, int radius) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "chunk_map_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Request::chunkX, ByteBufCodecs.VAR_INT, Request::chunkZ, ByteBufCodecs.VAR_INT, Request::radius,
                Request::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** One chunk: its status for the asking player, and the names of the owners (for others' / border land). */
    /**
     * {@code owners}: comma-separated, a faction as "#colour" (the client shows its name), a player
     * without faction by name. {@code color}: RGB of the owning faction when there is exactly one, else -1.
     */
    public record Entry(int x, int z, int status, String owners, int color) {
        static final StreamCodec<RegistryFriendlyByteBuf, Entry> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Entry::x, ByteBufCodecs.VAR_INT, Entry::z, ByteBufCodecs.VAR_INT, Entry::status,
                ByteBufCodecs.stringUtf8(256), Entry::owners, ByteBufCodecs.INT, Entry::color, Entry::new);

        public Territory.Status statusEnum() {
            Territory.Status[] v = Territory.Status.values();
            return status >= 0 && status < v.length ? v[status] : Territory.Status.WILD;
        }
    }

    /** Server → client. Only chunks that are not wild are listed. */
    public record Reply(List<Entry> entries) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "chunk_map"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> STREAM_CODEC =
                Entry.CODEC.apply(ByteBufCodecs.list(4096)).map(Reply::new, Reply::entries);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client: latest reply (plain data). */
    public static volatile List<Entry> latest = List.of();

    public static void onReply(Reply reply, IPayloadContext context) {
        latest = reply.entries();
    }

    public static void onRequest(Request request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        int r = Math.max(0, Math.min(MAX_RADIUS, request.radius()));
        UUID me = player.getUUID();
        List<Entry> out = new ArrayList<>();
        for (int x = request.chunkX() - r; x <= request.chunkX() + r; x++) {
            for (int z = request.chunkZ() - r; z <= request.chunkZ() + r; z++) {
                ChunkPos pos = new ChunkPos(x, z);
                Territory.Status status = Territory.status(player.serverLevel(), pos, me);
                if (status == Territory.Status.WILD) {
                    continue;
                }
                List<String> names = new ArrayList<>();
                int color = -1;
                var owners = Territory.owners(player.serverLevel(), pos);
                for (String key : owners) {
                    if (key.startsWith("f:")) {
                        names.add("#" + key.substring(2));
                        var dye = net.minecraft.world.item.DyeColor.byName(key.substring(2), null);
                        if (dye != null && owners.size() == 1) {
                            color = com.gaodynasty.gdynworld.internal.faction.Factions.rgb(dye);
                        }
                    } else {
                        UUID owner = UUID.fromString(key.substring(2));
                        names.add(player.server.getProfileCache() != null
                                ? player.server.getProfileCache().get(owner).map(p -> p.getName()).orElse(key.substring(2, 10))
                                : key.substring(2, 10));
                    }
                }
                out.add(new Entry(x, z, status.ordinal(), String.join(",", names), color));
            }
        }
        PacketDistributor.sendToPlayer(player, new Reply(out));
    }

    /** Client-side lookup helper. */
    public static Map<Long, Entry> index() {
        Map<Long, Entry> map = new java.util.HashMap<>();
        for (Entry e : latest) {
            map.put(ChunkPos.asLong(e.x(), e.z()), e);
        }
        return map;
    }
}
