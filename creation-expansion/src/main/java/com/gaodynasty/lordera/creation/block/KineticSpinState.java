package com.gaodynasty.lordera.creation.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;

/**
 * 传动网客户端实时旋转状态桥接（由 {@code KineticNetwork.Client} 写入，由 {@code KineticRenderer} 读取并用原版 BakedModel 旋转绘制）。
 */
public final class KineticSpinState {
    public record BodySpin(Vec3 center, Direction facing, int kind, double signedRad) {}

    private static volatile Map<BlockPos, Double> worldSpeeds = Map.of();
    private static volatile List<BodySpin> bodySpins = List.of();

    private KineticSpinState() {}

    public static void update(Map<BlockPos, Double> speeds, List<BodySpin> onBodies) {
        worldSpeeds = speeds;
        bodySpins = onBodies;
    }

    public static double speedAt(BlockPos pos) {
        Double v = worldSpeeds.get(pos);
        return v != null ? v : 0.0;
    }

    public static List<BodySpin> bodySpins() {
        return bodySpins;
    }
}
