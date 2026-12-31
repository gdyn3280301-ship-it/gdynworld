package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/** 近处细节名额：最近的 {@link #NEAR_BUDGET} 个 NPC 画全细节，再多的降一档。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
final class NpcDetail {
    /** 全细节（影子、完整动画层）最多给几个 NPC。 */
    static final int NEAR_BUDGET = 64;
    private static double nearLimit = Double.MAX_VALUE;
    private static final double[] nearest = new double[NEAR_BUDGET];
    private static final it.unimi.dsi.fastutil.doubles.DoubleComparator FARTHEST_FIRST =
            (a, b) -> Double.compare(b, a);

    /** 第 {@value #NEAR_BUDGET} 近的 NPC 离镜头多远（比它远的降一档）；不到这么多 NPC 时不限。 */
    static double nearLimit() {
        return nearLimit;
    }

    @SubscribeEvent
    static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            nearLimit = Double.MAX_VALUE;
            return;
        }
        if (mc.level.getGameTime() % 5 != 0) return;
        var cam = mc.gameRenderer.getMainCamera().getPosition();
        int n = 0;
        for (var e : mc.level.entitiesForRendering()) {
            if (!(e instanceof com.gaodynasty.gdynworld.internal.npc.GdynNpc)) continue;
            double d = e.distanceToSqr(cam);
            if (n < NEAR_BUDGET) {
                nearest[n++] = d;
                continue;
            }
            if (n++ == NEAR_BUDGET)
                it.unimi.dsi.fastutil.doubles.DoubleHeaps.makeHeap(nearest, NEAR_BUDGET, FARTHEST_FIRST);
            if (Double.compare(d, nearest[0]) < 0) {
                nearest[0] = d;
                it.unimi.dsi.fastutil.doubles.DoubleHeaps.downHeap(nearest, NEAR_BUDGET, 0, FARTHEST_FIRST);
            }
        }
        nearLimit = n <= NEAR_BUDGET ? Double.MAX_VALUE : Math.sqrt(nearest[0]);
    }

    private NpcDetail() {}
}
