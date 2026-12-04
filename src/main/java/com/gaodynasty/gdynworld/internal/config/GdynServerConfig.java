package com.gaodynasty.gdynworld.internal.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 服务端设置（存档的 serverconfig/gdynworld-server.toml）：逻辑 LOD 的距离阈值和降频倍率。
 */
public final class GdynServerConfig {
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.IntValue LOD_MEDIUM_CHUNKS;
    private static final ModConfigSpec.IntValue LOD_HIGH_CHUNKS;
    private static final ModConfigSpec.IntValue LOD_MEDIUM_MULTIPLIER;
    private static final ModConfigSpec.IntValue LOD_HIGH_MULTIPLIER;
    private static final ModConfigSpec.DoubleValue TNT_POWER;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("lod");
        LOD_MEDIUM_CHUNKS = b.comment("Chunk Manhattan distance to the nearest player from which logic counts as MEDIUM (may run slower)")
                .defineInRange("mediumChunks", 8, 1, 256);
        LOD_HIGH_CHUNKS = b.comment("Chunk Manhattan distance from which logic counts as HIGH (may pause when allowed)")
                .defineInRange("highChunks", 16, 2, 512);
        LOD_MEDIUM_MULTIPLIER = b.comment("@Update interval multiplier at MEDIUM").defineInRange("mediumMultiplier", 2, 1, 64);
        LOD_HIGH_MULTIPLIER = b.comment("@Update interval multiplier at HIGH (for updates that slow down but do not pause)")
                .defineInRange("highMultiplier", 4, 1, 256);
        b.pop();
        b.push("balance");
        TNT_POWER = b.comment("Explosion power of vanilla TNT (vanilla is 4.0)").defineInRange("tntPower", 3.0, 0.0, 16.0);
        b.pop();
        SPEC = b.build();
    }

    private GdynServerConfig() {}

    private static int get(ModConfigSpec.IntValue v, int fallback) {
        return SPEC.isLoaded() ? v.get() : fallback;
    }

    public static int lodMediumChunks() {
        return get(LOD_MEDIUM_CHUNKS, 8);
    }

    public static int lodHighChunks() {
        return Math.max(lodMediumChunks() + 1, get(LOD_HIGH_CHUNKS, 16));
    }

    public static int lodMediumMultiplier() {
        return get(LOD_MEDIUM_MULTIPLIER, 2);
    }

    public static double tntPower() {
        return SPEC.isLoaded() ? TNT_POWER.get() : 3.0;
    }

    public static int lodHighMultiplier() {
        return get(LOD_HIGH_MULTIPLIER, 4);
    }
}
