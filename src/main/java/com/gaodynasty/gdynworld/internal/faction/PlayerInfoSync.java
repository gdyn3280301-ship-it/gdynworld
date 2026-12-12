package com.gaodynasty.gdynworld.internal.faction;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 服务端 → 客户端：每个在线玩家的阵营和是否是 OP（控制模式里玩家头顶显示、判断敌友要用）。每 2 秒检查一次，有变化才发。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class PlayerInfoSync {
    public record Entry(UUID player, byte faction, boolean op) {
        static final StreamCodec<RegistryFriendlyByteBuf, Entry> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Entry::player,
                ByteBufCodecs.BYTE, Entry::faction,
                ByteBufCodecs.BOOL, Entry::op,
                Entry::new);
    }

    public record Payload(List<Entry> players, List<String> relations) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "player_info"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.composite(
                Entry.CODEC.apply(ByteBufCodecs.list(1024)), Payload::players,
                ByteBufCodecs.stringUtf8(128).apply(ByteBufCodecs.list(4096)), Payload::relations, Payload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 客户端收到的阵营关系（「a|b」→ 关系）。 */
    private static volatile Map<String, com.gaodynasty.gdynworld.api.script.Relation> clientRelations = Map.of();
    /** 客户端收到的。 */
    private static volatile Map<UUID, Entry> client = Map.of();

    private PlayerInfoSync() {}

    /** 要重发（有人进出、OP 权限变了）；阵营数据改了看 {@code Factions.version}。不每刻比对。 */
    private static boolean dirty = true;
    private static int seenFactions = Integer.MIN_VALUE;

    @SubscribeEvent
    static void onLogin(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        dirty = true;
    }

    @SubscribeEvent
    static void onLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        dirty = true;
    }

    @SubscribeEvent
    static void onPermissions(net.neoforged.neoforge.event.entity.player.PermissionsChangedEvent event) {
        dirty = true;   // 事件在改之前发；下一刻发的时候已经改好了
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        int v = Factions.version();
        if (!dirty && v == seenFactions) {
            return;
        }
        dirty = false;
        seenFactions = v;
        MinecraftServer server = event.getServer();
        Factions factions = Factions.get(server);
        List<Entry> now = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            DyeColor c = factions.of(p.getUUID());
            now.add(new Entry(p.getUUID(), (byte) (c != null ? c.getId() : -1), p.hasPermissions(2)));
        }
        List<String> rel = new ArrayList<>();
        factions.relations().forEach((k, v2) -> rel.add(k + "=" + v2.name()));
        java.util.Collections.sort(rel);
        PacketDistributor.sendToAllPlayers(new Payload(now, rel));
    }

    public static void onClient(Payload payload, IPayloadContext context) {
        Map<UUID, Entry> map = new HashMap<>();
        payload.players().forEach(e -> map.put(e.player(), e));
        client = map;
        Map<String, com.gaodynasty.gdynworld.api.script.Relation> rel = new HashMap<>();
        for (String s : payload.relations()) {
            int i = s.lastIndexOf('=');
            if (i > 0) {
                try {
                    rel.put(s.substring(0, i), com.gaodynasty.gdynworld.api.script.Relation.valueOf(s.substring(i + 1)));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        clientRelations = rel;
    }

    /** 客户端：这个玩家这一方的归属键（有阵营是阵营，没有就是自己）。 */
    public static String sideOf(UUID player) {
        DyeColor c = factionOf(player);
        return c != null ? Factions.sideOf(c) : "p:" + player;
    }

    /** 客户端：两方的关系，规则和服务端 {@link Factions#relation} 一样。 */
    public static com.gaodynasty.gdynworld.api.script.Relation relation(@Nullable String a, @Nullable String b) {
        if ((a == null || a.isEmpty()) && (b == null || b.isEmpty())) {
            return com.gaodynasty.gdynworld.api.script.Relation.NEUTRAL;
        }
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return com.gaodynasty.gdynworld.api.script.Relation.NONE;
        }
        if (a.equals(b)) {
            return com.gaodynasty.gdynworld.api.script.Relation.SELF;
        }
        if (a.startsWith("p:") && b.startsWith("p:")) {
            return com.gaodynasty.gdynworld.api.script.Relation.NEUTRAL;
        }
        String k = a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a;
        return clientRelations.getOrDefault(k, com.gaodynasty.gdynworld.api.script.Relation.HOSTILE);
    }

    /** 客户端：这个玩家的阵营，null 表示没有或还不知道。 */
    @Nullable
    public static DyeColor factionOf(UUID player) {
        Entry e = client.get(player);
        return e != null && e.faction() >= 0 ? DyeColor.byId(e.faction()) : null;
    }

    /** 客户端：这个玩家是不是 OP。 */
    public static boolean isOp(UUID player) {
        Entry e = client.get(player);
        return e != null && e.op();
    }
}
