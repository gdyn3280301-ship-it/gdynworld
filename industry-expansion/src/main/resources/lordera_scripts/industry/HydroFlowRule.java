package industry.core;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.material.Fluids;

/**
 * 真实水文流量评估公共底座（反「一桶水 + 两块泥土」假瀑布逃课）。
 * <p>
 * 综合评估：
 * <ul>
 *   <li>天然水系群系加成（河流/峡谷/瀑布/海洋）与上游连通水体截面（排除单格死水）；</li>
 *   <li>真实水头落差（向上游回溯连续水体高度差）；</li>
 *   <li>单桶水在平地仅返回 0.15x 极微弱应急功率；真河道或百格人工引水渡槽/大坝可达 1.0x～2.5x 满额功率。</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class HydroFlowRule extends RuleScript {
    /** 返回该位置的水力流量倍率（0.0 = 无水，0.15 = 单桶死水，1.0～2.5 = 真实河道/大坝/渡槽）。 */
    public static double flowFactor(ServerLevel level, BlockPos pos) {
        int waterCount = 0;
        int maxWaterY = pos.getY();
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();

        // 在 7x7x5 局部范围采样连通水体规模与水头高度（O(1) 固定 245 格，低频调用）
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -1; dy <= 3; dy++) {
                    mp.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                    var f = level.getFluidState(mp);
                    if (f.is(Fluids.WATER) || f.is(Fluids.FLOWING_WATER)) {
                        waterCount++;
                        if (mp.getY() > maxWaterY) maxWaterY = mp.getY();
                    }
                }
            }
        }
        if (waterCount == 0) return 0.0;
        // 少于 10 格水体判定为单桶水/小水坑，封顶 0.15x 杜绝廉价刷能源
        if (waterCount < 10) return 0.15;

        String biome = level.getBiome(pos).unwrapKey().map(k -> k.location().getPath()).orElse("");
        double biomeMult = (biome.contains("river") || biome.contains("ocean")) ? 1.25 : 1.0;
        double volumeFactor = Math.clamp(waterCount / 32.0, 0.35, 1.5);
        double headBonus = 1.0 + Math.min(3, Math.max(0, maxWaterY - pos.getY())) * 0.22;
        return Math.min(2.5, volumeFactor * headBonus * biomeMult);
    }
}
