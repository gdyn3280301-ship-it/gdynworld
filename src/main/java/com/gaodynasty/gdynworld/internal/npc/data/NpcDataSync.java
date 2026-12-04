package com.gaodynasty.gdynworld.internal.npc.data;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Column;
import com.gaodynasty.gdynworld.api.script.ColumnSpec;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * NPC 数据列同步到客户端：列的定义（登录时和有新列时发一次），每个 NPC 变了的值（只发给追踪它的玩家）。
 * 客户端按实体 ID 存一份，单位面板按列的显示说明画条。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class NpcDataSync {
    /** 一列的定义：下标、ID、显示说明（没有就是空图标）。 */
    public record Def(int index, String id, String icon, int color, float max, String label) {
        static final StreamCodec<RegistryFriendlyByteBuf, Def> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Def::index, ByteBufCodecs.stringUtf8(128), Def::id, ByteBufCodecs.stringUtf8(32), Def::icon,
                ByteBufCodecs.INT, Def::color, ByteBufCodecs.FLOAT, Def::max, ByteBufCodecs.stringUtf8(128), Def::label, Def::new);

        public boolean shown() {
            return !icon.isEmpty();
        }
    }

    public record DefsPayload(List<Def> defs) implements CustomPacketPayload {
        public static final Type<DefsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_columns"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DefsPayload> STREAM_CODEC = StreamCodec.composite(
                Def.CODEC.apply(ByteBufCodecs.list(1024)), DefsPayload::defs, DefsPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ValuesPayload(int entityId, int[] columns, float[] values) implements CustomPacketPayload {
        public static final Type<ValuesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_values"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ValuesPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.entityId);
                    buf.writeVarInt(p.columns.length);
                    for (int i = 0; i < p.columns.length; i++) {
                        buf.writeVarInt(p.columns[i]);
                        buf.writeFloat(p.values[i]);
                    }
                },
                buf -> {
                    int id = buf.readVarInt();
                    int n = Math.min(buf.readVarInt(), 1024);
                    int[] c = new int[n];
                    float[] v = new float[n];
                    for (int i = 0; i < n; i++) {
                        c[i] = buf.readVarInt();
                        v[i] = buf.readFloat();
                    }
                    return new ValuesPayload(id, c, v);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private NpcDataSync() {}

    private static List<Def> defs() {
        List<Def> out = new ArrayList<>();
        for (Column c : NpcTable.columns()) {
            if (!c.spec.isSynced()) {
                continue;
            }
            ColumnSpec.Display d = c.spec.display();
            out.add(d != null ? new Def(c.index, c.id, d.icon(), d.color(), d.max(), d.label())
                    : new Def(c.index, c.id, "", 0, 0, ""));
        }
        return out;
    }

    /** 有新列：发给所有人。 */
    static void columnsChanged() {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            PacketDistributor.sendToAllPlayers(new DefsPayload(defs()));
        }
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            PacketDistributor.sendToPlayer(p, new DefsPayload(defs()));
        }
    }

    @SubscribeEvent
    static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof GdynNpc npc && event.getEntity() instanceof ServerPlayer p) {
            NpcTable.sendAll(p, npc);
        }
    }

    // ---- 客户端 ----

    private static volatile List<Def> clientDefs = List.of();
    private static final Map<Integer, float[]> CLIENT_VALUES = new HashMap<>();

    public static void onDefs(DefsPayload payload, IPayloadContext context) {
        clientDefs = List.copyOf(payload.defs());
    }

    public static void onValues(ValuesPayload payload, IPayloadContext context) {
        synchronized (CLIENT_VALUES) {
            float[] arr = CLIENT_VALUES.get(payload.entityId());
            int need = 0;
            for (int c : payload.columns()) {
                need = Math.max(need, c + 1);
            }
            if (arr == null || arr.length < need) {
                arr = arr == null ? new float[need] : java.util.Arrays.copyOf(arr, need);
                CLIENT_VALUES.put(payload.entityId(), arr);
            }
            for (int i = 0; i < payload.columns().length; i++) {
                arr[payload.columns()[i]] = payload.values()[i];
            }
        }
    }

    /** 客户端：要显示在单位面板上的列。 */
    public static List<Def> shownDefs() {
        return clientDefs.stream().filter(Def::shown).toList();
    }

    /** 客户端：一个 NPC 某一列的值（没收到就是 0）。 */
    public static float value(int entityId, int column) {
        synchronized (CLIENT_VALUES) {
            float[] arr = CLIENT_VALUES.get(entityId);
            return arr != null && column < arr.length ? arr[column] : 0;
        }
    }

    /** 客户端：按列 ID 找下标（找不到 -1）。 */
    public static int index(String id) {
        for (Def d : clientDefs) {
            if (d.id().equals(id)) {
                return d.index();
            }
        }
        return -1;
    }

    @Nullable
    public static Def def(String id) {
        for (Def d : clientDefs) {
            if (d.id().equals(id)) {
                return d;
            }
        }
        return null;
    }
}
