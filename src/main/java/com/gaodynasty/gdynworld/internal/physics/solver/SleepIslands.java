package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Connected components sleep together. Preserve ascending body order when
 * committing islands so wake order does not depend on the worker count. */
final class SleepIslands {
    private static final float SLEEP_SPEED = 0.05F, SLEEP_TIME = 0.5F;
    private final List<int[]> sets = new ArrayList<>();
    private int[] freeSets = new int[8];
    private int freeCount;
    int[] records = new int[0];

    int[] release(int id) {
        int[] bodies = sets.set(id, null);
        if (freeCount == freeSets.length) freeSets = Arrays.copyOf(freeSets, freeCount * 2);
        freeSets[freeCount++] = id;
        return bodies;
    }

    // Bodies frequently alternate sleep and wake. Reuse only exact lengths:
    // wakeOne derives the contact count from the array length.
    private final java.util.ArrayDeque<int[]> singles = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<float[]> contacts = new java.util.ArrayDeque<>();

    void recycle(int[] group) {
        if (group.length == 1 && singles.size() < 512) singles.addLast(group);
    }

    float[] stash(int records, int stride) {
        return records == 1 && !contacts.isEmpty() ? contacts.removeLast() : new float[records * stride];
    }

    void recycle(float[] data, int stride) {
        if (data.length == stride && contacts.size() < 512) contacts.addLast(data);
    }

    private int[] parent = new int[0];

    private int root(int i) {
        while (parent[i] != i) i = parent[i] = parent[parent[i]];
        return i;
    }

    private void join(float[] invM, int a, int b) {
        if (invM[a] == 0 || invM[b] == 0) return;
        a = root(a);
        b = root(b);
        if (a < b) parent[b] = a;
        else parent[a] = b;
    }

    /** 一整岛都静了半秒才一起睡。 */
    private float[] least = new float[0];
    int[] ids = new int[0];
    private int[] members = new int[0], fill = new int[0], setOf = new int[0];
    private int[][] build = new int[0][];

    int plan(World world, float dt, int size, int[] awake, int awakeCount, float[] timer,
             int[] set, List<Wheel> rolling, int manifolds, int[] ma, int[] mb) {
        Shape[] shape = world.shape;
        float[] vel = world.vel, invM = world.invM;
        boolean any = false;
        for (int k = 0; k < awakeCount; k++) {
            int i = awake[k], o = i * 8;
            float r = shape[i].radius, v = vel[o] * vel[o] + vel[o + 1] * vel[o + 1] + vel[o + 2] * vel[o + 2]
                    + (vel[o + 3] * vel[o + 3] + vel[o + 4] * vel[o + 4] + vel[o + 5] * vel[o + 5]) * r * r;
            timer[i] = v < SLEEP_SPEED * SLEEP_SPEED ? timer[i] + dt : 0;
            any |= timer[i] >= SLEEP_TIME;
        }
        if (!any || !world.sleeping) return 0;
        if (parent.length < size) parent = new int[shape.length];
        for (int k = 0; k < awakeCount; k++) parent[awake[k]] = awake[k];
        for (int k = 0; k < manifolds; k++) join(invM, ma[k], mb[k]);
        for (Joint h : world.joints) if (set[h.a] < 0 && set[h.b] < 0) join(invM, h.a, h.b);
        for (Wheel w : rolling) if (w.ground > 0 && invM[w.ground] > 0 && set[w.ground] < 0) join(invM, w.a, w.ground);
        if (least.length < size) {
            int capacity = shape.length;
            least = new float[capacity];
            members = new int[capacity];
            ids = new int[capacity];
            records = new int[capacity];
            fill = new int[capacity];
            setOf = new int[capacity];
            build = new int[capacity][];
        }
        int active = awakeCount;
        for (int k = 0; k < active; k++) {
            int i = awake[k];
            least[i] = Float.MAX_VALUE;
            members[i] = fill[i] = 0;
        }
        for (int k = 0; k < awakeCount; k++) {
            int r = root(awake[k]);
            least[r] = Math.min(least[r], timer[awake[k]]);
            members[r]++;
        }
        int count = 0;
        for (int k = 0; k < active; k++) {
            int i = awake[k];
            if (least[root(i)] >= SLEEP_TIME) ids[count++] = i;
        }
        if (count == 0) return 0;
        for (int i = 1; i < count; i++) {
            if (ids[i - 1] > ids[i]) {
                Arrays.sort(ids, 0, count);
                break;
            }
        }
        for (int index = 0; index < count; index++) {
            int i = ids[index];
            records[i] = 0;
            int r = root(i);
            if (build[r] == null) {
                build[r] = members[r] == 1 && !singles.isEmpty() ? singles.removeLast() : new int[members[r]];
                if (freeCount > 0) {
                    setOf[r] = freeSets[--freeCount];
                    sets.set(setOf[r], build[r]);
                } else {
                    setOf[r] = sets.size();
                    sets.add(build[r]);
                }
            }
            build[r][fill[r]++] = i;
        }
        return count;
    }

    boolean selected(int body) { return build[root(body)] != null; }
    int island(int body) { return setOf[root(body)]; }

    void finish(int count) {
        for (int k = 0; k < count; k++) build[ids[k]] = null;
    }
}
