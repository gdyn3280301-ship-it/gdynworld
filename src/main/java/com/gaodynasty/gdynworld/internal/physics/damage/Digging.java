package com.gaodynasty.gdynworld.internal.physics.damage;

import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;

import java.util.function.ToDoubleFunction;

/** 坏了的方块接着挖，挖一半停手留着。两边共用。 */
public final class Digging {
    /** 客户端知道的，专用服务器上一直是 0。 */
    public static ToDoubleFunction<BlockPos> client = p -> 0;

    private Digging() {}

    /** 只剩这么多没坏，挖起来快这么多倍。 */
    public static float faster(float progress, BlockGetter level, BlockPos pos) {
        if (progress <= 0) return progress;
        double worn = level instanceof ServerLevel s ? DamageStore.get(s, pos) : client.applyAsDouble(pos);
        return worn <= 0 ? progress : (float) (progress / Math.max(0.05, 1 - worn));
    }

    /** 停手了，{@code done} 是把剩下的挖掉了几成。 */
    public static void left(ServerLevel level, BlockPos pos, float done) {
        if (done < 0.08F || !PhysicsRule.DAMAGE.on()) return;
        double was = DamageStore.get(level, pos);
        DamageStore.add(level, pos, Math.min(1, done) * (1 - was), 0.95, false);
    }
}
