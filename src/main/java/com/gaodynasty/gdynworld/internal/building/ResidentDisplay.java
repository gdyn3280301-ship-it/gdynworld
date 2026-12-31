package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Spot;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 住户显示：建筑脚本用 {@code residentSpots} 说住户待在哪，玩家离得近（{@link #RANGE} 格内）时，客户端用 NPC 模型把住户画在那里
 * （只是画出来的样子，不是实体）。服务端每 2 秒给每个玩家发一次附近建筑的住户位置和外观（有变化才发）。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ResidentDisplay {
    public static final double RANGE = 32.0;

    /** 一个要画的住户：世界坐标、朝向、姿势、外观（装备、名字）。 */
    public record Shown(double x, double y, double z, float yaw, byte pose, CompoundTag look) {
        static final StreamCodec<RegistryFriendlyByteBuf, Shown> CODEC = StreamCodec.of(
                (buf, s) -> {
                    buf.writeDouble(s.x);
                    buf.writeDouble(s.y);
                    buf.writeDouble(s.z);
                    buf.writeFloat(s.yaw);
                    buf.writeByte(s.pose);
                    buf.writeNbt(s.look);
                },
                buf -> new Shown(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readByte(),
                        java.util.Objects.requireNonNullElseGet((CompoundTag) buf.readNbt(), CompoundTag::new)));
    }

    public record Payload(Map<UUID, List<Shown>> buildings) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "resident_display"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.map(HashMap::new, net.minecraft.core.UUIDUtil.STREAM_CODEC, Shown.CODEC.apply(ByteBufCodecs.list(64))),
                Payload::buildings, Payload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static final Map<UUID, Payload> LAST = new HashMap<>();

    @SubscribeEvent
    static void onStop(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        LAST.clear();
    }

    @SubscribeEvent
    static void onDimension(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        LAST.remove(event.getEntity().getUUID());
    }
    /** 客户端收到的。 */
    private static volatile Map<UUID, List<Shown>> client = Map.of();

    private ResidentDisplay() {}

    public static Map<UUID, List<Shown>> client() {
        return client;
    }

    public static void onClient(Payload payload, IPayloadContext context) {
        client = payload.buildings();
    }

    /** 下线的玩家：忘掉上次发给他的（再上线照常重发）。 */
    @SubscribeEvent
    static void onLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        LAST.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 40 != 7) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerLevel level = player.serverLevel();
            Map<UUID, List<Shown>> out = new HashMap<>();
            for (BuildingInstance b : BuildingManager.get(level).near(player.position(), RANGE + 16)) {   // 区块索引，不遍历所有建筑
                if (b.residents().isEmpty() || Vec3.atCenterOf(b.bounds().getCenter()).distanceTo(player.position()) > RANGE + 16) {
                    continue;
                }
                List<Spot> spots = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.residentSpots(level, b);
                if (spots.isEmpty()) {
                    continue;
                }
                List<Shown> shown = new ArrayList<>();
                for (int i = 0; i < Math.min(spots.size(), b.residents().size()); i++) {
                    shown.add(place(b, spots.get(i), b.residents().get(i)));
                }
                out.put(b.id(), shown);
            }
            Payload payload = new Payload(out);
            if (!payload.equals(LAST.get(player.getUUID()))) {
                LAST.put(player.getUUID(), payload);
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    private static Shown place(BuildingInstance b, Spot spot, CompoundTag resident) {
        Vec3 local = StructureTemplate.transform(new Vec3(spot.x(), spot.y(), spot.z()), Mirror.NONE, b.rotation(), BlockPos.ZERO);
        BlockPos o = b.origin();
        float yaw = spot.yaw() + switch (b.rotation()) {
            case NONE -> 0;
            case CLOCKWISE_90 -> 90;
            case CLOCKWISE_180 -> 180;
            case COUNTERCLOCKWISE_90 -> 270;
        };
        CompoundTag look = new CompoundTag();
        for (String key : new String[] {"ArmorItems", "HandItems", "CustomName"}) {
            if (resident.contains(key)) {
                look.put(key, resident.get(key).copy());
            }
        }
        return new Shown(o.getX() + local.x, o.getY() + local.y, o.getZ() + local.z, yaw, (byte) spot.pose().ordinal(), look);
    }
}
