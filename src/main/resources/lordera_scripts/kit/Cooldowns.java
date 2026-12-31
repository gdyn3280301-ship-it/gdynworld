package core.kit;

import net.minecraft.core.BlockPos;

/** Stateless scheduling. Use multiples of the caller interval if scheduling in world ticks. */
public final class Cooldowns {
    private Cooldowns() {}

    /** Pass the invocation number (not gameTime) when calling from a periodic @Update. */
    public static boolean stagger(long tick, BlockPos pos, int period) {
        if (period < 1) throw new IllegalArgumentException("Expected positive period");
        int h = pos.hashCode() * 0x9e3779b9;
        return Math.floorMod(tick, period) == Math.floorMod(h ^ (h >>> 16), period);
    }
}
