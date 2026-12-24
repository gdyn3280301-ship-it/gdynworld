package com.gaodynasty.gdynworld.internal.physics.backend;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

/** 一串坑：中心 xyz、半径、往里的方向 xyz、深度。 */
public final class Dents {
    public static final int SIZE = 8;
    /** 一个物体最多记几个，画的时候每个模型只取离它最近的 8 个。 */
    public static final int MOST = 24;

    private Dents() {}

    /** 离得近的并成一个更深的，满了就顶掉最浅的。 */
    static float[] add(float[] all, Vec3 at, Vec3 in, double radius, double depth) {
        int n = all.length / SIZE, to = -1;
        for (int i = 0; i < n && to < 0; i++) {
            int o = i * SIZE;
            double dx = all[o] - at.x, dy = all[o + 1] - at.y, dz = all[o + 2] - at.z, r = Math.max(radius, all[o + 3]) * 0.5;
            if (dx * dx + dy * dy + dz * dz < r * r && all[o + 4] * in.x + all[o + 5] * in.y + all[o + 6] * in.z > 0.7) to = i;
        }
        if (to >= 0) {
            float[] out = all.clone();
            int o = to * SIZE;
            out[o + 3] = Math.max(out[o + 3], (float) radius);
            // 已经凹进去的地方越来越难再凹
            out[o + 7] = (float) Math.max(out[o + 7], Math.min(out[o + 3] * 0.9, Math.hypot(out[o + 7], depth)));
            return out;
        }
        if (n < MOST) to = n;
        else {
            to = 0;
            for (int i = 1; i < n; i++) if (all[i * SIZE + 7] < all[to * SIZE + 7]) to = i;
            if (all[to * SIZE + 7] >= depth) return all;
        }
        float[] out = java.util.Arrays.copyOf(all, Math.max(all.length, (to + 1) * SIZE));
        double[] v = {at.x, at.y, at.z, radius, in.x, in.y, in.z, depth};
        for (int i = 0; i < SIZE; i++) out[to * SIZE + i] = (float) v[i];
        return out;
    }

    static void write(FriendlyByteBuf b, float[] all) {
        b.writeByte(all.length / SIZE);
        for (float v : all) b.writeFloat(v);
    }

    static float[] read(FriendlyByteBuf b) {
        int n = b.readUnsignedByte();
        if (n > MOST) throw new IllegalArgumentException("Too many dents");
        float[] out = new float[n * SIZE];
        for (int i = 0; i < out.length; i++) out[i] = b.readFloat();
        return out;
    }

    public static int[] bits(float[] all) {
        int[] out = new int[all.length];
        for (int i = 0; i < out.length; i++) out[i] = Float.floatToIntBits(all[i]);
        return out;
    }

    public static float[] of(int[] bits) {
        float[] out = new float[Math.min(MOST, bits.length / SIZE) * SIZE];
        for (int i = 0; i < out.length; i++) out[i] = Float.intBitsToFloat(bits[i]);
        return out;
    }
}
