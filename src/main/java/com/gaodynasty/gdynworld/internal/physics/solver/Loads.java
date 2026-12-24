package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.Arrays;

/** 一个物体这一刻在哪些地方受了多大的力，物体自己的方向，位置相对质心。重力和均匀的力不在里面：它们不会把物体扯开。 */
public final class Loads {
    /** 位置 3，力 3，绕那一点的力矩 3。 */
    static final int SIZE = 9;
    float[] data = new float[SIZE * 8];
    int count;
    /** 记进来的力乘这么多：一刻分几步时按步平均。 */
    public float share = 1;
    /** 这一步连接一共给了多少冲量，剩下的算接触的。 */
    final double[] joints = new double[3], start = new double[3], pushed = new double[3];
    double pressed;
    /** 各接触点沿自己法线的力加起来。 */
    final double[] along = new double[3];

    /** 每一步从第几条开始。 */
    private int[] marks = new int[4];
    private int steps;
    /** 这一刻是撞上了什么，不是平稳受力。 */
    public boolean sudden;
    /** 因为只看最狠的一步，力放大了几倍。 */
    public int times = 1;
    /** 上一刻一共受了多大的力。 */
    private double before;

    public void clear() {
        count = steps = 0;
    }

    void mark() {
        if (steps == marks.length) marks = Arrays.copyOf(marks, steps * 2);
        marks[steps++] = count;
    }

    /** 撞击只在一步里：按步平均会把它抹掉大半，改成只看最狠的那一步。平稳受力时什么都不变。 */
    public void peak() {
        sudden = false;
        times = 1;
        if (steps < 2) return;
        double all = 0, most = 0;
        int best = 0;
        for (int s = 0; s < steps; s++) {
            double sum = 0;
            for (int i = marks[s]; i < (s + 1 < steps ? marks[s + 1] : count); i++) {
                int o = i * SIZE;
                sum += Math.sqrt(data[o + 3] * data[o + 3] + data[o + 4] * data[o + 4] + data[o + 5] * data[o + 5]);
            }
            all += sum;
            if (sum <= most) continue;
            most = sum;
            best = s;
        }
        sudden = all > 1.5 * before;   // 比上一刻大得多才是撞上了，平时有点抖不算
        before = all;
        if (sudden && most * steps < 1.6 * all) sudden = false;
        if (!sudden) return;
        int from = marks[best], n = (best + 1 < steps ? marks[best + 1] : count) - from, to = marks[0];
        System.arraycopy(data, from * SIZE, data, to * SIZE, n * SIZE);
        count = to + n;
        for (int i = to; i < count; i++) for (int k = 3; k < SIZE; k++) data[i * SIZE + k] *= steps;
        times = steps;
        steps = 0;
    }

    public int count() {
        return count;
    }

    public void add(double x, double y, double z, double fx, double fy, double fz, double tx, double ty, double tz) {
        if (count * SIZE == data.length) data = Arrays.copyOf(data, data.length * 2);
        int o = count++ * SIZE;
        data[o] = (float) x; data[o + 1] = (float) y; data[o + 2] = (float) z;
        data[o + 3] = (float) fx; data[o + 4] = (float) fy; data[o + 5] = (float) fz;
        data[o + 6] = (float) tx; data[o + 7] = (float) ty; data[o + 8] = (float) tz;
    }

    public void get(int i, double[] out) {
        for (int k = 0; k < SIZE; k++) out[k] = data[i * SIZE + k];
    }
}
