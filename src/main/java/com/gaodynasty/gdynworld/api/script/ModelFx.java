package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 模型效果：改 NPC 模型本身的样子（冻结、受击闪白、溶解、描边、石化、幽灵、着色……），不是在旁边贴一块图。
 * <pre>{@code
 * ModelFx.flash(npc);                                   // 受击闪白
 * ModelFx.frozen(npc, 3.0);                             // 冻住 3 秒
 * ModelFx.dissolve(npc, 1.5, 0xFF7A1A);                 // 1.5 秒烧着溶解掉（死亡演出）
 * long h = ModelFx.outline(boss, 0xFFD60A);             // 一直描金边（精英怪）
 * ModelFx.remove(boss, h);
 * ModelFx.apply(npc, "local:my_fx", ModelFx.Mode.OVERLAY, 2.0, 0x34C759, 0.5);   // 自己写的模型着色器
 * }</pre>
 * <ul>
 *   <li>三种画法：{@link Mode#OVERLAY} 在原模型上叠一层（冻结、闪白、石化、着色）；{@link Mode#REPLACE} 用它代替皮肤（溶解、幽灵，
 *       盔甲和手持物品照画；要连装备一起不画的传 {@code hideGear}，比如死亡溶解）；
 *       {@link Mode#OUTLINE} 把模型放大一点只画背面，露出一圈轮廓。</li>
 *   <li>着色器拿到：皮肤贴图 {@code Sampler0}、光照、法线、顶点颜色（{@code color}），{@code fx.x} = 进度（0~1，一直挂着的是 0），
 *       {@code fx.y} = 参数。每个 NPC 的进度和参数在顶点里，几百个 NPC 用同一种效果也是一次提交。</li>
 *   <li>只有正在生效的 NPC 多画一遍；远处（渲染降档的）NPC 不画叠加层和描边，替换类照常。</li>
 *   <li>一直挂着的（{@code seconds <= 0}）服务端记着，后来走近的玩家也看得到；实体没了自动清掉。</li>
 * </ul>
 * 自己写模型着色器：顶点着色器用内置的 {@code gdynworld:model_fx}，json 写 {@code "attributes": ["Position","Color","UV0","UV1","UV2","Normal"]}，
 * 采样器 {@code Sampler0}、{@code Sampler2}（参考内置的 {@code gdynworld:model_frozen}）。服务端 {@code gdynworld/packs/local/shaders/} 下的也行。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ModelFx {
    private static final AtomicLong NEXT = new AtomicLong(1);

    /** 怎么画：叠一层 / 替换皮肤 / 描边。 */
    public enum Mode { OVERLAY, REPLACE, OUTLINE }

    /** 一个模型效果（同步给客户端的样子）。 */
    /** {@code hideGear}：期间不画盔甲和手持物品（死亡溶解这种整个人消失的）；替换皮肤本身不隐藏装备。 */
    public record Effect(long handle, ResourceLocation shader, Mode mode, int ticks, int color, float param, long start, boolean hideGear) {}

    /** 一直挂着的（要给后来走近的玩家补发）：实体 UUID → 效果。 */
    private static final Map<UUID, List<Effect>> LOOPING = new HashMap<>();

    private ModelFx() {}

    // ---- 现成的 ----

    /** 受击闪白（0.2 秒）。 */
    public static long flash(Entity e) {
        return apply(e, "gdynworld:model_flash", Mode.OVERLAY, 0.2, 0xFFFFFF, 0);
    }

    /** 冻结：整个变冰蓝带冰裂纹，最后化开。 */
    public static long frozen(Entity e, double seconds) {
        return apply(e, "gdynworld:model_frozen", Mode.OVERLAY, seconds, 0xA8DCFF, 0.6);
    }

    /** 溶解：一块块烧掉消失，边缘发 {@code color} 的光（替换皮肤，适合死亡演出、传送）。 */
    public static long dissolve(Entity e, double seconds, int color) {
        return apply(e, "gdynworld:model_dissolve", Mode.REPLACE, seconds, color, 0, true);   // 整个人溶解：装备一起不画
    }

    /** 一直描边（精英、选中、目标标记）。 */
    public static long outline(Entity e, int color) {
        return apply(e, "gdynworld:model_outline", Mode.OUTLINE, 0, color, 0);
    }

    /** 石化（{@code seconds <= 0} 一直石化）。 */
    public static long stone(Entity e, double seconds) {
        return apply(e, "gdynworld:model_stone", Mode.OVERLAY, seconds, 0xFFFFFF, 1);
    }

    /** 幽灵：半透明、边缘亮、扫描线（替换皮肤）。{@code seconds <= 0} 一直。 */
    public static long ghost(Entity e, double seconds, int color) {
        return apply(e, "gdynworld:model_ghost", Mode.REPLACE, seconds, 0xCC000000 | (color & 0xFFFFFF), 0);
    }

    /** 着色：一明一暗地叠一层颜色（绿 = 中毒，红 = 狂暴，金 = 增益），{@code strength} 0~1。 */
    public static long tint(Entity e, double seconds, int color, double strength) {
        return apply(e, "gdynworld:model_tint", Mode.OVERLAY, seconds, color, strength);
    }

    // ---- 通用 ----

    /**
     * 给实体加一个模型效果。{@code seconds <= 0} 一直挂着（用 {@link #remove} 撤）；{@code color} 是 RGB 或 ARGB（透明度 0 按不透明）；
     * {@code param} 是着色器的 {@code fx.y}。返回句柄。
     */
    public static long apply(Entity e, String shader, Mode mode, double seconds, int color, double param) {
        return apply(e, shader, mode, seconds, color, param, false);
    }

    /** 同上，{@code hideGear} 时期间也不画盔甲和手持物品（替换皮肤和隐藏装备是两件事，默认只换皮肤、装备照画）。 */
    public static long apply(Entity e, String shader, Mode mode, double seconds, int color, double param, boolean hideGear) {
        if (!(e.level() instanceof ServerLevel level)) {
            return 0;
        }
        long handle = NEXT.getAndIncrement();
        int ticks = seconds <= 0 ? 0 : Math.max(1, (int) Math.round(seconds * 20));
        int argb = (color >>> 24) == 0 ? 0xFF000000 | color : color;
        Effect fx = new Effect(handle, ResourceLocation.parse(shader), mode, ticks, argb, (float) param, level.getGameTime(), hideGear);
        if (ticks == 0) {
            LOOPING.computeIfAbsent(e.getUUID(), k -> new ArrayList<>()).add(fx);
        }
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(e, new Payload(e.getId(), fx, false));
        return handle;
    }

    /** 撤掉一个。 */
    public static void remove(Entity e, long handle) {
        List<Effect> list = LOOPING.get(e.getUUID());
        if (list != null) {
            list.removeIf(f -> f.handle() == handle);
            if (list.isEmpty()) {
                LOOPING.remove(e.getUUID());
            }
        }
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(e,
                new Payload(e.getId(), new Effect(handle, ResourceLocation.withDefaultNamespace("empty"), Mode.OVERLAY, 0, 0, 0, 0, false), true));
    }

    @SubscribeEvent
    static void onStartTracking(PlayerEvent.StartTracking event) {
        List<Effect> list = LOOPING.get(event.getTarget().getUUID());
        if (list != null && event.getEntity() instanceof ServerPlayer p) {
            for (Effect fx : list) {
                PacketDistributor.sendToPlayer(p, new Payload(event.getTarget().getId(), fx, false));
            }
        }
    }

    @SubscribeEvent
    static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) {
            LOOPING.remove(event.getEntity().getUUID());
        }
    }

    /** 服务端 → 客户端：给这个实体加（或撤掉）一个模型效果。 */
    public record Payload(int entity, Effect fx, boolean remove) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "model_fx"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.entity);
                    buf.writeBoolean(p.remove);
                    buf.writeLong(p.fx.handle());
                    buf.writeResourceLocation(p.fx.shader());
                    buf.writeEnum(p.fx.mode());
                    buf.writeVarInt(p.fx.ticks());
                    buf.writeInt(p.fx.color());
                    buf.writeFloat(p.fx.param());
                    buf.writeBoolean(p.fx.hideGear());
                },
                buf -> {
                    int entity = buf.readVarInt();
                    boolean remove = buf.readBoolean();
                    return new Payload(entity, new Effect(buf.readLong(), buf.readResourceLocation(), buf.readEnum(Mode.class), buf.readVarInt(),
                            buf.readInt(), buf.readFloat(), 0, buf.readBoolean()), remove);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Payload p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.npc.ModelFxClient.receive(p.entity(), p.fx(), p.remove()));
        }
    }
}
