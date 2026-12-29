package com.gaodynasty.gdynworld.api.physics;

/**
 * Per-cell response for penetrable material. Forces are in solver mass units * blocks/s^2.
 * Yield is the surface force; resistance adds force per block of current penetration.
 * Compaction adds force per block of remembered compression. Recovery is blocks/s.
 * Viscosity is force per block/s. Extraction is pull-out force at full engagement.
 * Fracture work is force * blocks; positive infinity keeps the cell intact under compression.
 */
public record Penetration(double yieldStrength, double resistance, double compaction, double viscosity,
                          double extraction, double recovery, double fractureWork) {
    public Penetration {
        if (!(yieldStrength >= 0 && yieldStrength <= 1e9 && resistance >= 0 && resistance <= 1e9
                && compaction >= 0 && compaction <= 1e9 && viscosity >= 0 && viscosity <= 1e6
                && extraction >= 0 && extraction <= 1e9 && recovery >= 0 && recovery <= 1e6
                && fractureWork > 0)) throw new IllegalArgumentException("Invalid penetration profile");
    }
}
