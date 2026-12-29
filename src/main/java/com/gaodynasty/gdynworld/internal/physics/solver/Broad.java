package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.Arrays;

/**
 * 粗筛：动态包围盒树。每个物体一片叶子，叶子的盒子比物体宽一圈，没走出这一圈就不用改树。
 * 插入时挑让总表面积增加最少的位置，回头更新祖先时顺手转一下，查询一直是对数级；大船和小碎块混在一起也不怕。
 */
final class Broad {
    private static final double FAT = 0.1;
    private double[] b = new double[64 * 6];
    /** 叶子：left = -1，right = 物体编号。 */
    private int[] up = new int[64], left = new int[64], right = new int[64];
    private int root = -1, size, free = -1;
    private int[] leaf = new int[0];

    // A tree revision covers every change to a fat leaf and its traversal order.
    // During the read-only parallel pass each awake body owns exactly one cache.
    private static final class Neighbours {
        long revision;
        int size;
        int[] ids = new int[8];
    }
    private long revision = 1;
    private Neighbours[] neighbours = new Neighbours[0];

    void ensure(int n) {
        int old = leaf.length;
        if (n <= old) return;
        leaf = Arrays.copyOf(leaf, Math.max(n, old * 2));
        neighbours = Arrays.copyOf(neighbours, leaf.length);
        Arrays.fill(leaf, old, leaf.length, -1);
    }

    /** Rebuild the separate CCD tree. Its leaf ids are dense indices valid for this step only. */
    void rebuild(int count, double[] boxes) {
        ensure(count);
        Arrays.fill(leaf, 0, count, -1);
        root = -1;
        for (int i = 0; i < count; i++) update(i, boxes);
    }

    private int node() {
        if (root < 0) {   // 空树从头发号，见 World.add
            size = 0;
            free = -1;
        }
        if (free >= 0) {
            int i = free;
            free = up[i];
            return i;
        }
        if (size == up.length) {
            up = Arrays.copyOf(up, size * 2);
            left = Arrays.copyOf(left, size * 2);
            right = Arrays.copyOf(right, size * 2);
            b = Arrays.copyOf(b, size * 12);
        }
        return size++;
    }

    private void release(int i) {
        up[i] = free;
        free = i;
    }

    void update(int i, double[] box) {
        int o = i * 6, l = leaf[i];
        if (l >= 0) {
            int q = l * 6;
            boolean in = true, loose = false;
            for (int d = 0; d < 3; d++) {
                in &= box[o + d] >= b[q + d] && box[o + 3 + d] <= b[q + 3 + d];
                loose |= b[q + 3 + d] - b[q + d] > box[o + 3 + d] - box[o + d] + 6 * FAT;   // 慢下来以后盒子会缩
            }
            if (in && !loose) return;
            unlink(l);
        } else {
            leaf[i] = l = node();
        }
        int q = l * 6;
        for (int d = 0; d < 3; d++) {
            b[q + d] = box[o + d] - FAT;
            b[q + 3 + d] = box[o + 3 + d] + FAT;
        }
        revision++;
        left[l] = -1;
        right[l] = i;
        insert(l);
    }

    void remove(int i) {
        int l = leaf[i];
        if (l < 0) return;
        unlink(l);
        revision++;
        neighbours[i] = null;
        release(l);
        leaf[i] = -1;
    }

    /** 两个节点并起来的表面积（一半）。 */
    private double area(int x, int y) {
        x *= 6;
        y *= 6;
        double u = Math.max(b[x + 3], b[y + 3]) - Math.min(b[x], b[y]), v = Math.max(b[x + 4], b[y + 4]) - Math.min(b[x + 1], b[y + 1]),
                w = Math.max(b[x + 5], b[y + 5]) - Math.min(b[x + 2], b[y + 2]);
        return u * v + v * w + w * u;
    }

    private void insert(int l) {
        if (root < 0) {
            root = l;
            up[l] = -1;
            return;
        }
        int at = root;
        while (left[at] >= 0) {
            double own = area(at, at), with = area(at, l), extra = with - own;
            int x = left[at], y = right[at];
            double cx = area(x, l) + extra - (left[x] < 0 ? 0 : area(x, x)), cy = area(y, l) + extra - (left[y] < 0 ? 0 : area(y, y));
            if (with < cx && with < cy) break;
            at = cx < cy ? x : y;
        }
        int p = node(), g = up[at];
        up[p] = g;
        left[p] = at;
        right[p] = l;
        up[at] = up[l] = p;
        if (g < 0) root = p;
        else if (left[g] == at) left[g] = p;
        else right[g] = p;
        refit(p);
    }

    private void unlink(int l) {
        int p = up[l];
        if (p < 0) {
            root = -1;
            return;
        }
        int s = left[p] == l ? right[p] : left[p], g = up[p];
        up[s] = g;
        if (g < 0) root = s;
        else {
            if (left[g] == p) left[g] = s;
            else right[g] = s;
            refit(g);
        }
        release(p);
    }

    private void merge(int i) {
        int o = i * 6, x = left[i] * 6, y = right[i] * 6;
        for (int d = 0; d < 3; d++) {
            b[o + d] = Math.min(b[x + d], b[y + d]);
            b[o + 3 + d] = Math.max(b[x + 3 + d], b[y + 3 + d]);
        }
    }

    private void refit(int i) {
        for (; i >= 0; i = up[i]) {
            rotate(i, left[i], right[i], true);
            rotate(i, right[i], left[i], false);
            merge(i);
        }
    }

    /** 把 a 的孩子 x 和另一个孩子 y 底下的一支对换，如果这样 y 更小。 */
    private void rotate(int a, int x, int y, boolean xLeft) {
        if (left[y] < 0) return;
        int p = left[y], q = right[y];
        double now = area(y, y), swapP = area(x, q), swapQ = area(x, p);
        if (Math.min(swapP, swapQ) >= now * 0.999) return;
        boolean first = swapP < swapQ;
        int out = first ? p : q;
        if (first) left[y] = x;
        else right[y] = x;
        up[x] = y;
        if (xLeft) left[a] = out;
        else right[a] = out;
        up[out] = a;
        merge(y);
    }

    /** 和这个范围相交的物体写进 {@code out[0]}（会扩容），返回数量；{@code out[1]} 当栈用。只读，可以多线程同时查。 */
    private long previousRevision;
    private boolean stable;
    void beginRound() {
        stable = previousRevision == revision;
        previousRevision = revision;
    }

    // Keep the existing neighbour cache for stable trees. On overflow, regenerate
    // the entire chunk in Java before processing any pair or waking any body.
    boolean batch(java.lang.invoke.MethodHandle query, double[] boxes, int[] awake, int first, int count, World.Out out) {
        if (stable || count<8 || count>128 || root<0) return false;
        int capacity=count*48+1;
        if (out.candidates==null || out.candidates.length<capacity) out.candidates=new int[capacity];
        try {
            int end=(int)query.invokeExact(b,left,right,boxes,awake,out.candidates,root,first,count);
            return end>=count+1 && end<=out.candidates.length && out.candidates[count]==end;
        } catch (LinkageError | java.lang.invoke.WrongMethodTypeException unavailable) {
            return false;
        } catch (Throwable failure) {
            throw new IllegalStateException("BVH batch failed",failure);
        }
    }

    boolean swept(java.lang.invoke.MethodHandle op,double[] boxes,double[] queries,int first,int n,int[] out) {
        if (root<0) return false;
        try {
            int size=(int)op.invokeExact(b,left,right,boxes,queries,out,root,first,n);
            return size>=n+1 && size<=out.length && out[n]==size;
        } catch (LinkageError | java.lang.invoke.WrongMethodTypeException unavailable) {
            return false;
        } catch (Throwable failure) {
            throw new IllegalStateException("Swept BVH batch failed",failure);
        }
    }

    int candidates(int id, double[] boxes, int[][] out) {
        int p = id * 6;
        if (!stable) return query(boxes, boxes[p], boxes[p+1], boxes[p+2], boxes[p+3], boxes[p+4], boxes[p+5], out);
        Neighbours cache = neighbours[id];
        if (cache == null) neighbours[id] = cache = new Neighbours();
        if (cache.revision != revision) {
            int q = leaf[id] * 6;
            int n = query(null, b[q], b[q+1], b[q+2], b[q+3], b[q+4], b[q+5], out);
            cache.revision = revision;
            cache.size = n;
            if (n <= 32) {
                if (cache.ids.length < n) cache.ids = new int[32];
                System.arraycopy(out[0], 0, cache.ids, 0, n);
            }
        }
        if (cache.size > 32)
            return query(boxes, boxes[p], boxes[p+1], boxes[p+2], boxes[p+3], boxes[p+4], boxes[p+5], out);
        int n = 0;
        if (out[0].length < cache.size) out[0] = new int[32];
        for (int h = 0; h < cache.size; h++) {
            int j = cache.ids[h], q = j * 6;
            if (boxes[q] > boxes[p+3] || boxes[q+3] < boxes[p] || boxes[q+1] > boxes[p+4]
                    || boxes[q+4] < boxes[p+1] || boxes[q+2] > boxes[p+5] || boxes[q+5] < boxes[p+2]) continue;
            out[0][n++] = j;
        }
        return n;
    }

    int query(double[] boxes, double x0, double y0, double z0, double x1, double y1, double z1, int[][] out) {
        if (root < 0) return 0;
        int n = 0, top = 1;
        int[] o = out[0], st = out[1];
        double[] b = this.b;
        st[0] = root;
        while (top > 0) {
            int i = st[--top], q = i * 6;
            if (b[q] > x1 || b[q + 3] < x0 || b[q + 1] > y1 || b[q + 4] < y0 || b[q + 2] > z1 || b[q + 5] < z0) continue;
            if (left[i] >= 0) {
                if (top + 2 > st.length) st = out[1] = Arrays.copyOf(st, st.length * 2);
                st[top++] = left[i];
                st[top++] = right[i];
                continue;
            }
            int j = right[i];
            q = j * 6;
            if (boxes != null && (boxes[q] > x1 || boxes[q + 3] < x0 || boxes[q + 1] > y1 || boxes[q + 4] < y0 || boxes[q + 2] > z1 || boxes[q + 5] < z0)) continue;
            if (n == o.length) o = out[0] = Arrays.copyOf(o, n * 2);
            o[n++] = j;
        }
        return n;
    }
}
