package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.LinkedHashMap;

/**
 * NPC 合批：原版画实体时每换一种贴图（身体、盔甲、手持物品……）就把前面攒的交给显卡一次，几百个 NPC 就是几千次提交，
 * 弱显卡主要卡在这里。这里给 NPC 一个自己的缓冲：每种贴图（{@link RenderType}）各一块，NPC 的模型、盔甲、物品都往里攒，
 * 所有实体画完时（{@code AFTER_ENTITIES}）每种只提交一次。画出来的东西和原来一模一样，只是提交次数从「每个 NPC 几次」变成「每种贴图一次」。
 * <ul>
 *   <li>只在画世界的实体阶段接管（背包预览、住户头像这些界面里画的 NPC 照旧）；</li>
 *   <li>半透明的照原版排序后提交；不能合并的类型（少数特殊的）照原版的共享缓冲走。</li>
 * </ul>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class NpcBatch extends MultiBufferSource.BufferSource {
    private static final NpcBatch INSTANCE = new NpcBatch();
    /** 正在画世界的实体（这段时间里 NPC 往这里攒）。 */
    private static boolean active;

    private NpcBatch() {
        super(new ByteBufferBuilder(1 << 16), new LinkedHashMap<>());
    }

    /** NPC 渲染用哪个缓冲：画世界实体时（传进来的是主缓冲）换成合批的，别的情况照旧。 */
    static MultiBufferSource route(MultiBufferSource given) {
        if (!active) return given;
        var base = com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.unwrap(given);   // 对象通道在记录这个 NPC：合批照旧，记录跟着走
        if (base != Minecraft.getInstance().renderBuffers().bufferSource()) return given;
        return base == given ? INSTANCE : com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.rebase(given, INSTANCE);
    }

    /** 画世界实体时的主缓冲，或者这里合批的缓冲。 */
    public static boolean world(MultiBufferSource buffers) {
        return active && (buffers == INSTANCE || buffers == Minecraft.getInstance().renderBuffers().bufferSource());
    }

    public static MultiBufferSource shared() {
        return INSTANCE;
    }

    @Override
    public VertexConsumer getBuffer(RenderType type) {
        if (type.canConsolidateConsecutiveGeometry() && !fixedBuffers.containsKey(type)) {
            fixedBuffers.put(type, new ByteBufferBuilder(Math.max(type.bufferSize(), 1 << 16)));   // 第一次见到的贴图：给它一块自己的缓冲
        }
        return super.getBuffer(type);
    }

    // ---- 近处细节名额：最近的 NEAR_BUDGET 个画全细节，再多的降一档 ----

    /** 全细节（影子、完整动画层）最多给几个 NPC。 */
    public static final int NEAR_BUDGET = 64;
    private static double nearLimit = Double.MAX_VALUE;

    /** 第 {@value #NEAR_BUDGET} 近的 NPC 离镜头多远（比它远的降一档）；不到这么多 NPC 时不限。 */
    static double nearLimit() {
        return nearLimit;
    }

    @SubscribeEvent
    static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.level.getGameTime() % 5 != 0) {
            return;
        }
        var cam = mc.gameRenderer.getMainCamera().getPosition();
        double[] d = new double[64];
        int n = 0;
        for (var e : mc.level.entitiesForRendering()) {
            if (e instanceof com.gaodynasty.gdynworld.internal.npc.GdynNpc) {
                if (n == d.length) {
                    d = java.util.Arrays.copyOf(d, n * 2);
                }
                d[n++] = e.distanceToSqr(cam);
            }
        }
        if (n <= NEAR_BUDGET) {
            nearLimit = Double.MAX_VALUE;
            return;
        }
        java.util.Arrays.sort(d, 0, n);
        nearLimit = Math.sqrt(d[NEAR_BUDGET - 1]);
    }

    @SubscribeEvent
    static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
            active = com.gaodynasty.gdynworld.internal.client.RenderMode.custom();   // 接下来画实体（关了或开着光影时照原版画）
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            active = false;
            INSTANCE.endBatch();   // 每种贴图提交一次
        }
    }
}
