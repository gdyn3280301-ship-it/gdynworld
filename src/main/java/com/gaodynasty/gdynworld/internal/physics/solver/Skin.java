package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.Arrays;

/** 一个盒子各面的摩擦（-x +x -y +y -z +z，按盒子自己的方向）和弹性，-1 = 用整个物体的。不可变。 */
public final class Skin {
    private final float[] v;

    private Skin(float[] v) {
        this.v = v;
    }

    /** {@code raw} 七个数：六面的摩擦、弹性。 */
    public static Skin of(float... raw) {
        if (raw.length != 7) throw new IllegalArgumentException("Invalid skin");
        for (int i = 0; i < 7; i++) if (raw[i] != -1 && !(raw[i] >= 0 && raw[i] <= (i == 6 ? 1 : 2.5F))) throw new IllegalArgumentException("Friction must be 0..2.5 and bounce 0..1");
        return new Skin(raw.clone());
    }

    public static Skin all(float friction, float bounce) {
        float[] v = new float[7];
        Arrays.fill(v, friction);
        v[6] = bounce;
        return of(v);
    }

    public Skin face(int face, float friction) {
        float[] c = v.clone();
        c[face] = friction;
        return of(c);
    }

    public float friction(int face) {
        return v[face];
    }

    public float bounce() {
        return v[6];
    }

    @Override public boolean equals(Object o) {
        return o instanceof Skin s && Arrays.equals(v, s.v);
    }

    @Override public int hashCode() {
        return Arrays.hashCode(v);
    }

    public float[] raw() {
        return v.clone();
    }
}
