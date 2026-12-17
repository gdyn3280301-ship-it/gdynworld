package com.gaodynasty.gdynworld.internal.client.fx.sodium;

/**
 * Sodium 区块编译线程上「当前方块 / 当前面」的材质编号。Sodium 的紧凑顶点里材质字节只用了低 3 位（mip、镂空阈值），
 * 我们的编号放高 5 位，所以 Sodium 下最多 31 种（超出的写 0，{@code TerrainLayers.materialLimit()} 报 31）。
 */
public final class SodiumMaterialBits {
    private SodiumMaterialBits() {}

    public static final int LIMIT = 31;
    private static final ThreadLocal<int[]> CURRENT = ThreadLocal.withInitial(() -> new int[] {0, 0});

    /** 0 = 方块级，1 = 面级（-1 不覆盖）。 */
    public static int[] state() { return CURRENT.get(); }

    public static int bits(int sodiumBits) {
        int[] s = CURRENT.get();
        int id = s[1] >= 0 ? s[1] : s[0];
        if (id <= 0 || id > LIMIT) return sodiumBits;
        return (sodiumBits & 7) | (id << 3);
    }
}
