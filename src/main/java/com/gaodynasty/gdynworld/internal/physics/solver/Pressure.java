package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.ArrayList;

import static com.gaodynasty.gdynworld.internal.physics.solver.Kernel.*;

/** Serial gather/scatter around the parallel solver. No level reads or callbacks from PGS lanes. */
final class Pressure {
    static final class Packing {
        float depth;
        double time;
    }
    private double time;
    private final java.util.BitSet soft = new java.util.BitSet();
    private boolean media;
    private final java.util.BitSet surface = new java.util.BitSet();

    // No boundary manifold exists deep inside a continuous volume. Use a single
    // submerged center sample only when the body has no medium surface constraint.
    void interior(World world,int body,float dt) {
        if (surface.get(body)) return;
        int v = body*8, r = body*3;
        int x = (int)Math.floor(world.pos[r]+world.dlt[v]);
        int y = (int)Math.floor(world.pos[r+1]+world.dlt[v+1]);
        int z = (int)Math.floor(world.pos[r+2]+world.dlt[v+2]);
        var grid = world.terrain;
        var section = grid.loaded(x,y,z);
        if (section == null || section.permeable == null) return;
        var material = section.bearings[(y&15)<<8 | (z&15)<<4 | x&15];
        if (material == null || material.medium()==null || !grid.solid(x,y,z)) return;
        var m = material.medium();
        float[] u = world.vel;
        double speed = Math.sqrt(u[v]*u[v]+u[v+1]*u[v+1]+u[v+2]*u[v+2]);
        double scale = dt*world.invM[body];
        double resistance = m.yieldStrength()+m.resistance()+m.compaction();
        float gain = (float)(Math.max(0,1-scale*resistance/Math.max(speed,1e-8))/(1+scale*m.viscosity()));
        for (int d=0;d<3;d++) u[v+d] *= gain;
    }
    boolean embedded(int k,int j) { return media && k>=0 && soft.get(k*4+j); }

    static final class Cell {
        com.gaodynasty.gdynworld.api.physics.Penetration profile;
        float depth,work;
        Grid source;
        Grid.Section section;
        int index, x, y, z, count, part;
        float force, speed, limit, excess, crush;
    }

    private static final class Point {
        Cell cell;
        Wheel wheel;
        int v, o, t, slot;
        float peak;
        boolean reverse, duplicate;
        int other;
        float share;

        float speed(float[] c, float[] velocity) {
            int arm = reverse ? t + 3*W : t;
            float speed = velocity[v] * c[o] + velocity[v+1] * c[o+W] + velocity[v+2] * c[o+2*W]
                    + velocity[v+3] * c[arm] + velocity[v+4] * c[arm+W] + velocity[v+5] * c[arm+2*W];
            if (other != 0) {
                int b = other;
                speed -= velocity[b] * c[o] + velocity[b+1] * c[o+W] + velocity[b+2] * c[o+2*W]
                        + velocity[b+3] * c[t+3*W] + velocity[b+4] * c[t+4*W] + velocity[b+5] * c[t+5*W];
            }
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
            cell.source = grid;
            cell.section = section;
            cell.index = index;
            cell.x = x;
            cell.y = y;
            cell.z = z;
            cell.profile = material.medium();
            cell.depth = cell.work = 0;
            cell.count = 0;
            cell.part = part;
            cell.speed = cell.excess = cell.crush = 0;
            cell.force = material.force() * (grid.owner != null || grid.solid(x, y - 1, z) ? 1 : material.unsupported());
        } else if (part != 0) {
            cell.part = part;
        }
        cell.count++;
        if (count == points.size()) points.add(new Point());
        Point p = points.get(count++);
        p.other = 0;
        p.duplicate = false;
        p.cell = cell;
        p.slot = manifold*4+j;
        p.peak = 0;
        p.wheel = wheel;
        p.reverse = body < 0;
        p.v = Math.abs(body) * 8;
        p.o = o;
        p.t = o + (P + j * PS) * W;
    }

    void pair(Grid grid, int x, int y, int z, int a, int b, int o, int j, int manifold) {
        int start = count;
        add(grid,x,y,z,a,o,j,null,manifold,0);
        if (start == count) return;
        Point point = points.get(start);
        point.other = b * 8;
        point.duplicate = start > 0 && points.get(start-1).other != 0 && points.get(start-1).slot == point.slot;
    }

    void prepare(World world, float[] c, float[] velocity, float h, int manifolds, float dt) {
        time += dt;
        soft.clear();
        surface.clear();
        media = false;
        this.h = h;
        saturated.clear();
        dragCount=-1;
        sampled = count != 0;
        if (!sampled) return;
        if (integrated.length < manifolds*4) integrated = new float[manifolds*8];
        java.util.Arrays.fill(integrated,0,manifolds*4,-1F);
        for (int i = 0; i < count; i++) {
            Point p = points.get(i);
            if (p.cell.profile != null) {
                media = true;
                surface.set(p.v/8);
                if (p.other!=0) surface.set(p.other/8);
                float depth = p.wheel == null ? -c[p.t+S0*W] : p.wheel.sinkDepth();
                p.cell.depth = Math.max(p.cell.depth,Math.min(1,depth));
                if (p.wheel == null) {
                    soft.set(p.slot);
                    saturated.set(p.slot>>2);
                }
            }
            p.cell.speed += p.wheel == null ? p.speed(c, velocity) : p.wheel.approach(world);
        }
        for (int i = 0; i < used; i++) {
            Cell b = cells.get(i);
            b.section.loads[b.index] = null;
            if (b.profile != null) {
                var m = b.profile;
                var memory = b.section.packing;
                Packing old = memory == null ? null : memory.get(b.index);
                float compressed = old == null ? 0 : (float)Math.max(0,old.depth-(time-old.time)*m.recovery());
                compressed = Math.max(compressed,b.depth);
                if (m.compaction()>0 && compressed>0) {
                    if (memory == null) b.section.packing = memory = new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>();
                    if (old == null) memory.put(b.index,old = new Packing());
                    old.depth = compressed;
                    old.time = time;
                } else if (old != null) memory.remove(b.index);
                b.limit = h*(float)(m.yieldStrength()+m.resistance()*b.depth+m.compaction()*compressed
                        + m.viscosity()*b.speed/b.count);
                continue;
            }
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
            p.share = limit;
            if (p.duplicate) limit = Math.min(limit,c[p.t + LIMIT * W]);
            c[p.t + LIMIT * W] = limit;
            c[p.t + JN * W] = Math.min(limit, c[p.t + JN * W]);
            // Never carry an old rigid surface's friction or stiff Baumgarte kick across a yielding seam.
            c[p.o + RATE * W] = 0;
            c[p.o + (F + JT) * W] = c[p.o + (F + FS + JT) * W] = c[p.o + JW * W] = 0;
        }
    }

    // Dissipative impulses at the contact, once per substep. The normal solver handles ingress.
    // Clamp by effective mass so neither pull-out nor lateral drag can reverse the relative speed.
    private static final boolean NATIVE_DRAG=Boolean.getBoolean("lordera.physics.nativeResistance");
    private int[] dragRows=new int[0];
    private int dragCount;
    private float[] scratch=new float[0];
    long nativeResistance;

    // Order matters for shared bodies. Wheel callbacks must stay interleaved, so
    // leave the entire step in Java whenever an active wheel is present.
    private int collectDrag(float[] c) {
        if (dragRows.length<count*6) dragRows=new int[count*6];
        int n=0;
        for (int i=0;i<count;i++) {
            Point p=points.get(i);
            Cell b=p.cell;
            var m=b.profile;
            if (m==null || b.depth<=0) continue;
            if (p.wheel!=null) return 0;
            if (p.share>c[p.t+LIMIT*W] || p.duplicate && points.get(i-1).share==p.share
                    && points.get(i-1).cell.profile!=null) continue;
            float dt=h*Math.min(1,b.depth*4)/b.count;
            int off=n++*6;
            dragRows[off]=p.reverse ? b.part*8 : p.v;
            dragRows[off+1]=p.reverse ? p.v : p.other;
            dragRows[off+2]=p.o;
            dragRows[off+3]=p.t;
            dragRows[off+4]=Float.floatToRawIntBits(dt*(float)m.extraction());
            dragRows[off+5]=Float.floatToRawIntBits(dt*(float)m.viscosity());
        }
        return n;
    }

    private boolean resistBatch(World world,float[] c) {
        if (count<64 || count>4096 || world.activeDynamics()==null) return false;
        if (dragCount<0) dragCount=collectDrag(c);
        if (dragCount<64 || world.vel.length>dragCount*64) return false;
        if (scratch.length<world.vel.length) scratch=new float[world.vel.length];
        System.arraycopy(world.vel,0,scratch,0,world.vel.length);
        try {
            if ((int)world.activeDynamics()[1].invokeExact(c,dragRows,scratch,dragCount)!=dragCount) return false;
        } catch (LinkageError | java.lang.invoke.WrongMethodTypeException unavailable) {
            dragCount=0;
            return false;
        } catch (Throwable failure) {
            throw new IllegalStateException("Material resistance failed",failure);
        }
        System.arraycopy(scratch,0,world.vel,0,world.vel.length);
        nativeResistance++;
        return true;
    }

    void resist(World world,float[] c) {
        if (!media || NATIVE_DRAG && resistBatch(world,c)) return;
        for (int i=0;i<count;i++) {
            Point p = points.get(i);
            Cell b = p.cell;
            var m = b.profile;
            if (m == null || b.depth<=0) continue;
            if (p.wheel == null && (p.share>c[p.t+LIMIT*W] ||
                    p.duplicate && points.get(i-1).share==p.share && points.get(i-1).cell.profile!=null)) continue;
            float dt = h*Math.min(1,b.depth*4)/b.count;
            float pull = dt*(float)m.extraction(), drag = dt*(float)m.viscosity();
            if (p.wheel != null) {
                p.wheel.resist(world,pull,drag);
                continue;
            }
            int a = p.reverse ? b.part*8 : p.v, other = p.reverse ? p.v : p.other;
            damp(c,world.vel,a,other,p.o,p.o,p.t,EM,pull,drag,true);
            for (int d=0;d<2;d++) damp(c,world.vel,a,other,p.o,p.o+(T1+d*3)*W,
                    p.o+(F+d*FS)*W,EMT,0,drag,false);
        }
    }

    private static void damp(float[] c,float[] v,int a,int b,int o,int axis,int row,int mass,
                             float pull,float drag,boolean outward) {
        float speed=0;
        for (int i=0;i<3;i++) speed += (v[b+i]-v[a+i])*c[axis+i*W]
                + v[b+3+i]*c[row+(3+i)*W] - v[a+3+i]*c[row+i*W];
        if (speed==0 || outward && speed<0) return;
        float j = Math.copySign(Math.min(Math.abs(speed)*c[row+mass*W],pull+drag*Math.abs(speed)),speed);
        for (int i=0;i<3;i++) {
            float f = j*c[axis+i*W];
            v[a+i] += c[o+MA*W]*f;
            v[a+3+i] += j*c[row+(6+i)*W];
            if (b==0) continue;
            v[b+i] -= c[o+MB*W]*f;
            v[b+3+i] -= j*c[row+(9+i)*W];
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
    void sample(World world,float[] c, float[] velocity) {
        for (int i = 0; i < count; i++) {
            Point p = points.get(i);
            if (p.wheel != null) {
                if (p.cell.profile != null && p.wheel.excess>0)
                    p.cell.work += h*p.wheel.normalLoad()*p.wheel.approach(world);
                continue;
            }
            float impulse = c[p.t + JN * W];
            if (!p.duplicate) integrated[p.slot] += impulse;
            if (p.share > c[p.t + LIMIT * W]) continue;
            if (impulse >= c[p.t + LIMIT * W]) {
                saturated.set(p.slot >> 2);
                float travel = p.speed(c, velocity) * h;
                if (p.duplicate && points.get(i-1).share == p.share) {
                    Point first = points.get(i-1);
                    first.peak -= travel * .5F;
                    first.cell.work -= impulse*travel*.5F;
                    travel *= .5F;
                }
                p.peak += travel;
                p.cell.work += impulse*travel;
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
            if (b.profile != null) damage = (float)(b.work / (h*b.profile.fractureWork()));
            if (b.source.owner != null) {
                if (world.pairOverload != null && damage > 0)
                    world.pairOverload.accept(b.source.owner,b.x,b.y,b.z,material.token(),Math.min(1,damage));
                b.source = null;
                b.section = null;
                continue;
            }
            b.source = null;
            if (sink != null && damage >= 1F) hide(world, b);
            b.section = null;
            if (sink != null && damage > 0)
                sink.accept(b.x, b.y, b.z, material.token(), Math.min(material.brittle() ? 5 : 1, damage));
        }
        used = count = 0;
    }
}
