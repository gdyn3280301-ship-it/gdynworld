package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.ArrayList;

import static com.gaodynasty.gdynworld.internal.physics.solver.Kernel.*;

/** Serial gather/scatter around the parallel solver. No level reads or callbacks from PGS lanes. */
final class Pressure {
    static final class Cell {
        Grid.Section section;
        int index, x, y, z, count, part;
        float force, speed, limit, excess, crush;
    }

    private static final class Point {
        Cell cell;
        Wheel wheel;
        int v, o, t, slot;
        float peak;
        boolean reverse;

        float speed(float[] c, float[] velocity) {
            int arm = reverse ? t + 3*W : t;
            float speed = velocity[v] * c[o] + velocity[v+1] * c[o+W] + velocity[v+2] * c[o+2*W]
                    + velocity[v+3] * c[arm] + velocity[v+4] * c[arm+W] + velocity[v+5] * c[arm+2*W];
            return Math.max(0, reverse ? -speed : speed);
        }
    }

    private final ArrayList<Cell> cells = new ArrayList<>();
    private final ArrayList<Point> points = new ArrayList<>();
    private int used, count;
    private float h;
    private float[] integrated = new float[0];
    private boolean sampled;
    private final java.util.BitSet saturated = new java.util.BitSet();

    boolean yielded(int manifold) { return sampled && saturated.get(manifold); }

    float impulse(int manifold, int j) {
        return sampled ? integrated[manifold*4+j] : -1;
    }

    void add(Grid grid, int x, int y, int z, int body, int o, int j, Wheel wheel, int manifold, int part) {
        Grid.Section section = grid.loaded(x, y, z);
        if (section == null) return;
        int index = (y & 15) << 8 | (z & 15) << 4 | x & 15;
        Grid.Bearing material = section.bearings[index];
        if (material == null) return;
        if (section.loads == null) section.loads = new Cell[4096];
        Cell cell = section.loads[index];
        if (cell == null) {
            if (used == cells.size()) cells.add(new Cell());
            cell = cells.get(used++);
            section.loads[index] = cell;
            cell.section = section;
            cell.index = index;
            cell.x = x;
            cell.y = y;
            cell.z = z;
            cell.count = 0;
            cell.part = part;
            cell.speed = cell.excess = cell.crush = 0;
            cell.force = material.force() * (grid.solid(x, y - 1, z) ? 1 : material.unsupported());
        } else if (part != 0) {
            cell.part = part;
        }
        cell.count++;
        if (count == points.size()) points.add(new Point());
        Point p = points.get(count++);
        p.cell = cell;
        p.slot = manifold*4+j;
        p.peak = 0;
        p.wheel = wheel;
        p.reverse = body < 0;
        p.v = Math.abs(body) * 8;
        p.o = o;
        p.t = o + (P + j * PS) * W;
    }

    void prepare(World world, float[] c, float[] velocity, float h, int manifolds) {
        this.h = h;
        saturated.clear();
        sampled = count != 0;
        if (!sampled) return;
        if (integrated.length < manifolds*4) integrated = new float[manifolds*8];
        java.util.Arrays.fill(integrated,0,manifolds*4,-1F);
        for (int i = 0; i < count; i++) {
            Point p = points.get(i);
            p.cell.speed += p.wheel == null ? p.speed(c, velocity) : p.wheel.approach(world);
        }
        for (int i = 0; i < used; i++) {
            Cell b = cells.get(i);
            b.section.loads[b.index] = null;
            b.limit = h * (b.force + b.section.bearings[b.index].drag() * b.speed / b.count);
        }
        for (int i = 0; i < count; i++) {
            Point p = points.get(i);
            float limit = p.cell.limit / p.cell.count;
            if (p.wheel != null) {
                p.wheel.cap(limit);
                continue;
            }
            integrated[p.slot] = 0;
            c[p.t + LIMIT * W] = limit;
            c[p.t + JN * W] = Math.min(limit, c[p.t + JN * W]);
            // Never carry an old rigid surface's friction or stiff Baumgarte kick across a yielding seam.
            c[p.o + RATE * W] = 0;
            c[p.o + (F + JT) * W] = c[p.o + (F + FS + JT) * W] = c[p.o + JW * W] = 0;
        }
    }

    // Suppress a fully failed voxel for the rest of this job, including CCD and wheel rays.
    // Restore the snapshot before main-thread validation. No block or chunk writes here.
    private final ArrayList<Grid.Section> hidden = new ArrayList<>();
    private int[] indices = new int[16];

    private void hide(World world, Cell cell) {
        if (cell.part != 0) {
            world.hidePart(cell.part);
            return;
        }
        Grid.Section s = cell.section;
        int i = cell.index;
        if ((s.rows[i >> 4] & (1 << (i & 15))) == 0) return;
        if (hidden.size() == indices.length) indices = java.util.Arrays.copyOf(indices, indices.length*2);
        indices[hidden.size()] = i;
        hidden.add(s);
        s.rows[i >> 4] &= ~(1 << (i & 15));
    }

    void restore() {
        for (int j = 0; j < hidden.size(); j++) {
            int i = indices[j];
            hidden.get(j).rows[i >> 4] |= 1 << (i & 15);
        }
        hidden.clear();
    }

    // Count the converged impulse once per substep, not once per PGS iteration.
    // A yielding contact can disappear before the last substep of the same impact.
    void sample(float[] c, float[] velocity) {
        for (int i = 0; i < count; i++) {
            Point p = points.get(i);
            if (p.wheel != null) continue;
            float impulse = c[p.t + JN * W];
            integrated[p.slot] += impulse;
            if (impulse >= c[p.t + LIMIT * W]) {
                saturated.set(p.slot >> 2);
                p.peak += p.speed(c, velocity) * h;
            }
        }
    }

    void finish(World world, World.Overload sink) {
        for (int i = 0; i < count; i++) {
            Point p = points.get(i);
            if (p.wheel != null) {
                p.cell.excess += p.wheel.excess;
                p.wheel = null;
            } else {
                p.cell.crush = Math.max(p.cell.crush, p.peak);
            }
        }
        for (int i = 0; i < used; i++) {
            Cell b = cells.get(i);
            Grid.Bearing material = b.section.bearings[b.index];
            float crushDist = material.brittle() ? 0.025F : 0.08F;
            float damage = Math.max(b.limit > 0 ? b.excess / b.limit : 0, b.crush / crushDist);
            if (sink != null && damage >= 1F) hide(world, b);
            b.section = null;
            if (sink != null && damage > 0)
                sink.accept(b.x, b.y, b.z, material.token(), Math.min(material.brittle() ? 5 : 1, damage));
        }
        used = count = 0;
    }
}
