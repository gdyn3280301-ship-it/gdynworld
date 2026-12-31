package com.gaodynasty.gdynworld.api.physics;

import net.minecraft.world.level.block.state.BlockState;

/**
 * Dimensionless game coefficients for a local blast. Transfer couples the two sides of a
 * solid voxel (0 = reflecting, 1 = open). Absorption damps the local wave per step.
 * Strength scales the block resistance used to determine fracture, independently of flow.
 */
public record BlastMaterial(double transfer, double absorption, double strength) {
    public BlastMaterial {
        if (!(transfer >= 0 && transfer <= 1 && absorption >= 0 && absorption <= 1
                && strength > 0 && Double.isFinite(strength)))
            throw new IllegalArgumentException("Invalid blast material");
    }

    public static BlastMaterial of(BlockState state) {
        double r = Math.max(0, state.getBlock().getExplosionResistance());
        double hard = r / (2 + r);
        if (!Double.isFinite(hard)) hard = 1;
        return new BlastMaterial(0.6 * (1 - hard), 0.1 + 0.45 * (1 - hard), 1);
    }
}
