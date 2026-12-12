package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.phys.Vec3;

/**
 * NPC 本体走过的路（多体节排法用）：两端每刻各记一次，挪了一小段才记一个点，只留够用的长度。
 * {@link #at} 按「从现在的位置往回走了多远」取路上的点；从近到远依次取时是摊还 O(1)。
 * 本体一下挪得太远（传送）时整条路重来，节会沿当时的朝向直直排在身后。
 */
public final class BodyTrail {
    private static final double STEP = 0.2;

    private double[] xs, ys, zs;
    private int head = -1, size;
    private double capacityLength;
    /** {@link #at} 的游标：上一次停在第几段、那一段开头离现在多远。 */
    private int cursor;
    private double cursorStart;
    private double lastQuery = -1;
    private Vec3 now = Vec3.ZERO;

    public BodyTrail(double length) {
        resize(length);
    }

    /** 改要记的长度（清空重来）。 */
    public void resize(double length) {
        capacityLength = Math.max(1, length);
        int n = (int) Math.ceil(capacityLength / STEP) + 4;
        xs = new double[n];
        ys = new double[n];
        zs = new double[n];
        head = -1;
        size = 0;
    }

    /** 引擎每刻调：记下本体现在的位置（{@code yaw} 用于路还空着时往身后补直线）。 */
    public void record(Vec3 pos, float yaw) {
        now = pos;
        lastQuery = -1;
        cursor = 0;
        cursorStart = 0;
        if (size > 0) {
            double dx = pos.x - xs[head], dy = pos.y - ys[head], dz = pos.z - zs[head];
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 > 64) {
                size = 0;   // 传送：重来
            } else if (d2 < STEP * STEP) {
                return;
            }
        }
        if (size == 0) {
            // 第一次：沿朝向往身后铺一条直线，节一开始就排好
            double bx = Math.sin(Math.toRadians(yaw)), bz = -Math.cos(Math.toRadians(yaw));
            int n = xs.length;
            for (int i = n - 1; i >= 0; i--) {
                push(pos.x + bx * i * STEP, pos.y, pos.z + bz * i * STEP);
            }
            return;
        }
        push(pos.x, pos.y, pos.z);
    }

    private void push(double x, double y, double z) {
        head = (head + 1) % xs.length;
        xs[head] = x;
        ys[head] = y;
        zs[head] = z;
        size = Math.min(size + 1, xs.length);
    }

    /** 从现在的位置沿走过的路往回 {@code distance} 格的点（超出记的长度就取最远那个点）。 */
    public Vec3 at(double distance) {
        if (size == 0) {
            return now;
        }
        if (distance < lastQuery) {
            cursor = 0;
            cursorStart = 0;
        }
        lastQuery = distance;
        // 第 0 段：现在的位置 → 最新的点；第 k 段：第 k-1 新的点 → 第 k 新的点
        double ax, ay, az;
        int k = cursor;
        double start = cursorStart;
        while (true) {
            if (k == 0) {
                ax = now.x;
                ay = now.y;
                az = now.z;
            } else {
                int a = idx(k - 1);
                ax = xs[a];
                ay = ys[a];
                az = zs[a];
            }
            if (k >= size) {
                return new Vec3(ax, ay, az);
            }
            int b = idx(k);
            double dx = xs[b] - ax, dy = ys[b] - ay, dz = zs[b] - az;
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (start + len >= distance || k == size - 1) {
                cursor = k;
                cursorStart = start;
                double t = len <= 1e-9 ? 0 : Math.min(1, (distance - start) / len);
                return new Vec3(ax + dx * t, ay + dy * t, az + dz * t);
            }
            start += len;
            k++;
        }
    }

    private int idx(int k) {
        return Math.floorMod(head - k, xs.length);
    }
}
