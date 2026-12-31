package com.gaodynasty.gdynworld.internal.physics.solver;

import com.gaodynasty.gdynworld.internal.physics.solver.World.Out;
import static com.gaodynasty.gdynworld.internal.physics.solver.World.TERRAIN;
import static com.gaodynasty.gdynworld.internal.physics.solver.World.matrix;
import static com.gaodynasty.gdynworld.internal.physics.solver.World.shapes;

/** Per-world continuous collision detection. Workers sample the same start state.
 * Only the final serial pass writes each body's rotation and accepted travel. */
final class ContinuousCollision {
    private final World world;
    private int[] ignore;
    private double[] box;
    private float[] stop = new float[0];

    ContinuousCollision(World world) { this.world = world; }

    void resolve(float dt, Crew crew, int[] awake, int awakeCount, boolean[] ghost, int[] ignore, double[] box) {
        this.ignore = ignore;
        this.box = box;
        if (stop.length < awakeCount) stop = new float[world.shape.length];
        int fastCount = fastBodies(awake, awakeCount, ghost);
        if (fastCount > 0) {
            indexSweeps(fastCount);
            // Scratch belongs to a task, not a body. Bound the retained memory after explosions.
            var ops=NativeSolver.CCD ? world.activeDynamics() : null;
            int stride = Math.max(ops!=null && fastCount>=32 ? 16 : 1,(fastCount + 63) / 64);
            int tasks = (fastCount + stride - 1) / stride;
            Out[] outs = world.scratch(tasks);
            var geometry = world.activeGeometry();
            crew.run(tasks, k -> {
                int end = Math.min(fastCount, (k+1)*stride);
                Out o=outs[k];
                o.c.geometry=geometry;
                int start=k*stride, count=end-start;
                boolean batch=false;
                if (ops!=null && count>=8 && count<=128) {
                    if (o.sweepA==null || o.sweepA.length<count*48+1) {
                        o.sweepA=new int[count*48+1];
                        o.sweepB=new int[count*48+1];
                    }
                    batch=world.broad.swept(ops[2],box,envelopes,start,count,o.sweepA)
                            && crossings.swept(ops[2],envelopes,envelopes,start,count,o.sweepB);
                    if (batch) o.sweepQueries+=count;
                }
                for (int j=start;j<end;j++) stop[j]=sweep(j,o,dt,fastCount,batch ? j-start : -1);
            });
            for (int index = 0; index < fastCount; index++) {
                int i = fast[index];
                if (stop[index] >= 1) continue;
                world.swept++;
                float f = stop[index], back = f - 1;
                int o = i * 8;
                // 旋转退回去：绕总转角反着转
                world.turn(i, world.dlt[o + 3] * back, world.dlt[o + 4] * back, world.dlt[o + 5] * back, world.q, i * 4);
                for (int d = 0; d < 3; d++) world.dlt[o + d] *= f;
            }
        }
    }

    private float travel(int i) {
        int o = i * 8;
        return (float) Math.sqrt(world.dlt[o] * world.dlt[o] + world.dlt[o + 1] * world.dlt[o + 1] + world.dlt[o + 2] * world.dlt[o + 2]);
    }

    private int[] fast = new int[0];

    // Upper bound on the distance travelled by an extremity during this step.
    private float arc(int i) {
        if (i == 0) return 0;
        int v = i * 8;
        float x = world.dlt[v+3], y = world.dlt[v+4], z = world.dlt[v+5];
        return world.shape[i].radius * (float)Math.sqrt(x*x+y*y+z*z);
    }

    private int fastBodies(int[] awake, int awakeCount, boolean[] ghost) {
        if (fast.length < awakeCount) fast = new int[Integer.highestOneBit(awakeCount) * 2];
        int n = 0;
        for (int k = 0; k < awakeCount; k++) {
            int i = awake[k];
            if (!ghost[i] && travel(i) + arc(i) > world.shape[i].sweepThin * 0.5F) fast[n++] = i;
        }
        return n;
    }

    /** 物体走到这一步的 {@code f} 处时的姿态。 */
    private void at(int i, float f, double[] p, float[] r, float[] tmp) {
        int o = i * 8;
        for (int d = 0; d < 3; d++) p[d] = world.pos[i * 3 + d] + world.dlt[o + d] * (double) f;
        world.turn(i, world.dlt[o + 3] * (f - 1), world.dlt[o + 4] * (f - 1), world.dlt[o + 5] * (f - 1), tmp, 0);
        matrix(tmp[0], tmp[1], tmp[2], tmp[3], r, 0);
    }

    private final Broad crossings = new Broad();
    private double[] envelopes = new double[0];

    // The ordinary tree only pads each body's initial bounds by one thickness.
    // Two fast bodies can cross midway without either path reaching the other's start.
    private void indexSweeps(int count) {
        if (envelopes.length < count * 6) envelopes = new double[fast.length * 6];
        for (int k = 0; k < count; k++) {
            int i = fast[k], b = i * 6, v = i * 8;
            double pad = Math.min(2 * world.shape[i].radius, arc(i));
            for (int d = 0; d < 3; d++) {
                envelopes[k*6+d] = box[b+d] + Math.min(0, world.dlt[v+d]) - pad;
                envelopes[k*6+3+d] = box[b+3+d] + Math.max(0, world.dlt[v+d]) + pad;
            }
        }
        if (count > 1) crossings.rebuild(count, envelopes);
    }

    private float sweep(int index, Out o, float dt, int count, int slot) {
        int i = fast[index];
        Shape s = world.shape[i];
        double[] lo = o.lo, hi = o.hi;
        System.arraycopy(envelopes, index*6, lo, 0, 3);
        System.arraycopy(envelopes, index*6+3, hi, 0, 3);
        float yieldForce = world.yielding && world.invM[i] > 0 && dt > 0 ? 0.25F * travel(i) / (world.invM[i] * dt * dt) : 0;
        float best = (ignore[i] & TERRAIN) != 0 || open(lo, hi) ? 1 : sweep(i, 0, s, null, o, 1, yieldForce);
        int n = slot<0 ? world.broad.query(box, lo[0], lo[1], lo[2], hi[0], hi[1], hi[2], o.found) : o.sweepA[slot+1];
        for (int h = slot<0 ? 0 : o.sweepA[slot]; h < n; h++) {
            int j = slot<0 ? o.found[0][h] : o.sweepA[h];
            if (j == i || world.skips(i, j)) continue;
            if (yieldForce > 0 && world.yieldingParts.get(j) && canYieldPart(j, yieldForce)) continue;
            best = sweepPair(i, j, o, best);
        }
        if (count > 1 && best > 0) {
            n = slot<0 ? crossings.query(envelopes, lo[0], lo[1], lo[2], hi[0], hi[1], hi[2], o.found) : o.sweepB[slot+1];
            for (int h = slot<0 ? 0 : o.sweepB[slot]; h < n; h++) {
                int j = fast[slot<0 ? o.found[0][h] : o.sweepB[h]], b = j*6;
                if (j == i || world.skips(i, j)) continue;
                // Already examined by the ordinary query.
                if (box[b] <= hi[0] && box[b+3] >= lo[0] && box[b+1] <= hi[1] && box[b+4] >= lo[1]
                        && box[b+2] <= hi[2] && box[b+5] >= lo[2]) continue;
                best = sweepPair(i, j, o, best);
            }
        }
        return best;
    }

    private float sweepPair(int i, int j, Out o, float best) {
        Shape s = world.shape[i], t = world.shape[j];
        boolean flip = s.parts.length > 0 && (t.parts.length == 0 || t.n < s.n);
        return Math.min(best, flip ? sweep(j, i, t, s, o, best, 0) : sweep(i, j, s, t, o, best, 0));
    }

    private boolean canYieldPart(int part, float yieldForce) {
        int x = (int) Math.floor(world.pos[part * 3]), y = (int) Math.floor(world.pos[part * 3 + 1]), z = (int) Math.floor(world.pos[part * 3 + 2]);
        Grid.Section sec = world.terrain.loaded(x, y, z);
        if (sec == null) return false;
        Grid.Bearing mat = sec.bearings[(y & 15) << 8 | (z & 15) << 4 | x & 15];
        return mat != null && mat.force() < yieldForce;
    }

    /** 这一片里一格方块都没有：在天上飞的不用细扫。太大的不看，当作有。 */
    private boolean open(double[] lo, double[] hi) {
        int x0 = (int) Math.floor(lo[0] - 0.01), y0 = (int) Math.floor(lo[1] - 0.01), z0 = (int) Math.floor(lo[2] - 0.01);
        int x1 = (int) Math.floor(hi[0] + 0.01), y1 = (int) Math.floor(hi[1] + 0.01), z1 = (int) Math.floor(hi[2] + 0.01);
        if ((x1 - x0 + 1L) * (y1 - y0 + 1L) * (z1 - z0 + 1L) > 1000) return false;
        for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++)
            for (int x = x0; x <= x1; x += 64)
                if (world.terrain.row(x, Math.min(64, x1-x+1), y, z) != 0) return false;
        return true;
    }

    private float sweep(int a, int b, Shape s, Shape t, Out o, float end, float yieldForce) {
        int va = a * 8, vb = b * 8;
        float x = world.dlt[va] - world.dlt[vb], y = world.dlt[va + 1] - world.dlt[vb + 1], z = world.dlt[va + 2] - world.dlt[vb + 2];
        float thin = Math.min(s.sweepThin, t == null ? 0.5F : t.sweepThin), far = (float) Math.sqrt(x * x + y * y + z * z) + arc(a) + arc(b);
        float begin = 0;
        // Intersect relative center motion with the enclosing spheres before sampling
        // thin shapes. Rotation cannot take a point outside its world.shape radius.
        if (b != 0 && far * end > 4 * thin) {
            double dx = world.pos[a*3] - world.pos[b*3], dy = world.pos[a*3+1] - world.pos[b*3+1], dz = world.pos[a*3+2] - world.pos[b*3+2];
            double r = (double)s.radius + t.radius + 0.001;
            double c = dx*dx + dy*dy + dz*dz - r*r;
            double dot = dx*x + dy*y + dz*z;
            double vv = (double)x*x + (double)y*y + (double)z*z;
            if (c > 0 && dot >= 0) return 1;
            if (vv > 1e-12) {
                double disc = dot*dot - vv*c;
                if (disc < 0) return 1;
                double root = Math.sqrt(disc);
                begin = Math.max(0, (float)((-dot-root)/vv) - 1e-5F);
                end = Math.min(end, (float)((-dot+root)/vv) + 1e-5F);
                if (end <= begin) return 1;
            }
        }
        // Cheap cases keep the existing sample count. Spend the extra budget only after
        // the world.broad phase and relative sphere interval have failed to exclude a thin pair.
        int cap=thin<.025F ? 1024 : 256;
        int n=Math.min(cap,(int)Math.ceil(far*(end-begin)/thin));
        if (n < 1) return 1;
        // A fixed centimetre of allowed overlap can completely swallow a millimetre-scale plate.
        float limit = -Math.min(.25F*thin,Math.max(0.01F,0.1F*thin));
        // 开头已经陷着的（上一步扫掠停在表面上、转得太快退不回原来的朝向）不许再往里走
        limit = Math.min(limit, depth(a, b, s, t, o, 0, yieldForce) - 0.1F * thin);
        for (int k = 1; k <= n; k++) {
            float f = begin + (end-begin) * k / n;
            if (depth(a, b, s, t, o, f, yieldForce) >= limit) continue;
            float lo = begin + (end-begin) * (k - 1) / n, hi = f;
            for (int c = 0; c < 8; c++) {
                float m = (lo + hi) * 0.5F;
                if (depth(a, b, s, t, o, m, yieldForce) < limit) hi = m;
                else lo = m;
            }
            return lo;
        }
        return 1;
    }

    private float depth(int a, int b, Shape s, Shape t, Out o, float f, float yieldForce) {
        float[] tmp = o.m;
        at(a, f, o.at, o.ra, tmp);
        at(b, f, o.bt, o.rb, tmp);
        o.c.begin();
        o.c.skipYieldForce = b == 0 ? yieldForce : 0;
        o.c.cut(world.pairCut(a,b), world.pairCut(b,a), o.at);
        shapes(world.terrain, o, s, o.at, o.ra, t, o.bt, o.rb, 0);
        return o.c.deepest;
    }
}
