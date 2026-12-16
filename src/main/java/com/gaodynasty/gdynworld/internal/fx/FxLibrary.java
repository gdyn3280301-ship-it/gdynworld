package com.gaodynasty.gdynworld.internal.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 效果库：所有效果按 id 存在这里。内置的两端都有；脚本定义的（{@code Fx.define}）在服务端登记，然后同步给所有客户端。
 * 播放效果（{@code Fx.on / Fx.at}）就是告诉附近的客户端「在这里播这个 id（或者这段效果数据）」。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class FxLibrary {
    /** 内置效果的 id。 */
    public static final String CAST = "gdynworld:cast";
    public static final String PING = "gdynworld:ping";
    public static final String BURST = "gdynworld:burst";
    public static final String RETICLE_BRACKETS = "gdynworld:reticle_brackets";
    public static final String RETICLE_CIRCLE = "gdynworld:reticle_circle";
    public static final String RETICLE_CROSS = "gdynworld:reticle_cross";
    public static final String RETICLE_DIAMOND = "gdynworld:reticle_diamond";
    public static final String RETICLE_ARROW = "gdynworld:reticle_arrow";

    private static final Map<String, FxDef> BUILTIN = new HashMap<>();
    /** 脚本定义的（服务端登记；客户端收到同步的）。 */
    private static final Map<String, FxDef> CUSTOM = new ConcurrentHashMap<>();
    private static boolean dirty;

    static {
        // 放技能：两圈向外扩散的菱形（地上，格）。
        builtin(CAST, new FxDef(List.of(
                new FxDef.Layer(FxDef.diamond(), 0.5F, 2.8F, 0.92F, 0, 0, 700, 0, 0, 0.08F),
                new FxDef.Layer(FxDef.diamond(), 0.5F, 2.8F, 0.92F, 0, 250, 700, 0, 0, 0.08F)), false));
        // 点地：一个收缩的方框。
        builtin(PING, new FxDef(List.of(new FxDef.Layer(FxDef.square(), 0.9F, 0.25F, 0.9F, 0, 0, 500, 0, 0, 0.06F)), false));
        // 爆开：一圈快速扩大的环 + 转着的方框。
        builtin(BURST, new FxDef(List.of(
                new FxDef.Layer(FxDef.ring(32), 0.3F, 3.5F, 1, 0, 0, 500, 0, 0, 0.1F),
                new FxDef.Layer(FxDef.square(), 0.4F, 1.8F, 0.8F, 0, 0, 600, 180, 0, 0.06F)), false));
        // 准星（屏幕，像素；一直循环，大小慢慢呼吸）。
        builtin(RETICLE_BRACKETS, reticle(FxDef.brackets(), 0));
        builtin(RETICLE_CIRCLE, reticle(FxDef.ring(32), 0));
        builtin(RETICLE_CROSS, reticle(FxDef.cross(), 0));
        builtin(RETICLE_DIAMOND, reticle(FxDef.diamond(), 0));
        builtin(RETICLE_ARROW, new FxDef(List.of(
                new FxDef.Layer(FxDef.arrow(), 9, 9, 1, 1, 0, 1000, 0, 0, 1),
                new FxDef.Layer(FxDef.dot(), 1, 1, 1, 1, 0, 1000, 0, 0, 1)), true));
    }

    private static FxDef reticle(float[] shape, float spin) {
        return new FxDef(List.of(
                new FxDef.Layer(shape, 7, 9, 1, 1, 0, 700, spin, 0, 1),
                new FxDef.Layer(shape, 9, 7, 1, 1, 700, 700, spin, 0, 1),
                new FxDef.Layer(FxDef.dot(), 1, 1, 1, 1, 0, 1400, 0, 0, 1)), true);
    }

    private static void builtin(String id, FxDef def) {
        BUILTIN.put(id, def);
    }

    private FxLibrary() {}

    @Nullable
    public static FxDef get(String id) {
        FxDef d = CUSTOM.get(id);
        return d != null ? d : BUILTIN.get(id);
    }

    /** 服务端：登记（或替换）一个效果，下一刻同步给所有玩家。 */
    public static void define(String id, FxDef def) {
        if (BUILTIN.containsKey(id)) {
            throw new IllegalArgumentException("Fx id " + id + " is built in; pick another id");
        }
        CUSTOM.put(id, def);
        OWNERS.put(id, StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE)
                .walk(s -> s.map(StackWalker.StackFrame::getDeclaringClass).filter(com.gaodynasty.gdynworld.internal.script.Components::isScriptClass).findFirst().orElse(null)));
        dirty = true;
    }

    /** 每个脚本定义的效果是哪个脚本类定义的（重载时只清被换掉的脚本定义的）。 */
    private static final Map<String, Class<?>> OWNERS = new HashMap<>();

    /** 重载脚本时清掉脚本定义的（脚本会重新定义）。 */
    public static void clearCustom() {
        CUSTOM.clear();
        OWNERS.clear();
        dirty = true;
    }

    /** 只清被换掉的脚本（{@code stale}）定义的；没改的脚本不会重新定义，留着。 */
    public static void clearCustom(java.util.function.Predicate<Class<?>> stale) {
        if (CUSTOM.keySet().removeIf(id -> {
            Class<?> owner = OWNERS.get(id);
            return owner == null || stale.test(owner);
        })) dirty = true;
        OWNERS.keySet().retainAll(CUSTOM.keySet());
    }

    // ---- 同步 ----

    public record DefsPayload(Map<String, FxDef> defs) implements CustomPacketPayload {
        public static final Type<DefsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "fx_defs"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DefsPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.map(HashMap::new, ByteBufCodecs.stringUtf8(128), FxDef.CODEC, 1024), DefsPayload::defs, DefsPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void onDefs(DefsPayload payload, IPayloadContext context) {
        CUSTOM.clear();
        CUSTOM.putAll(payload.defs());
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            PacketDistributor.sendToPlayer(p, new DefsPayload(new HashMap<>(CUSTOM)));
        }
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (dirty) {
            dirty = false;
            PacketDistributor.sendToAllPlayers(new DefsPayload(new HashMap<>(CUSTOM)));
        }
    }

    // ---- 播放 ----

    /**
     * 服务端 → 客户端：播一个效果。{@code id} 是库里的 id，或者为空、用 {@code inline} 直接带效果数据。
     * {@code entity} ≥ 0 时跟着这个实体走（脚下），否则画在 {@code pos}。{@code color} 是 0 时用效果自己的颜色。
     */
    public record PlayPayload(String id, FxDef inline, int entity, Vec3 pos, int color) implements CustomPacketPayload {
        public static final Type<PlayPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "fx_play"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlayPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUtf(p.id, 128);
                    FxDef.CODEC.encode(buf, p.inline);
                    buf.writeVarInt(p.entity);
                    buf.writeDouble(p.pos.x);
                    buf.writeDouble(p.pos.y);
                    buf.writeDouble(p.pos.z);
                    buf.writeInt(p.color);
                },
                buf -> new PlayPayload(buf.readUtf(128), FxDef.CODEC.decode(buf), buf.readVarInt(),
                        new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static final FxDef EMPTY = new FxDef(List.of(), false);

    public static void playOn(Entity entity, String id, int color) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, new PlayPayload(id, EMPTY, entity.getId(), entity.position(), color));
    }

    public static void playAt(ServerLevel level, Vec3 pos, String id, int color) {
        PacketDistributor.sendToPlayersNear(level, null, pos.x, pos.y, pos.z, 96, new PlayPayload(id, EMPTY, -1, pos, color));
    }

    public static void playOn(Entity entity, FxDef def, int color) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, new PlayPayload("", def, entity.getId(), entity.position(), color));
    }

    public static void playAt(ServerLevel level, Vec3 pos, FxDef def, int color) {
        PacketDistributor.sendToPlayersNear(level, null, pos.x, pos.y, pos.z, 96, new PlayPayload("", def, -1, pos, color));
    }

    public static void onPlay(PlayPayload payload, IPayloadContext context) {
        FxDef def = payload.id().isEmpty() ? payload.inline() : get(payload.id());
        if (def != null && !def.layers().isEmpty()) {
            com.gaodynasty.gdynworld.internal.client.fx.FxRenderer.play(def, payload.entity(), payload.pos(), payload.color());
        }
    }
}
