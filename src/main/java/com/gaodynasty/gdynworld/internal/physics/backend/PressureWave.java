package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.BlastMaterial;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.internal.physics.damage.DamageStore;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

/** Server-thread, one-shot voxel wave. Snapshot, event filtering, solve, then commit. */
public final class PressureWave extends Explosion {
    private static final int N = 32*32*32, ORIGIN = 16*1057;
    static final int[] OFF = {-1,1,-32,32,-1024,1024};
    private final float[] peak = new float[N];
    private final byte[] direction = new byte[N];
    private final BlockPos base;
    private final ServerLevel world;
    private final int steps;
    private final IdentityHashMap<BodyBase, Load> loads = new IdentityHashMap<>();
    private final Wall[] walls = new Wall[N];
    private final List<Target> targets = new ArrayList<>();
    public record Outlet(ServerLevel level, Vec3 center,
                         com.gaodynasty.gdynworld.internal.portal.Door door, float radius, float amplitude) {}

    /** One transaction for source and exit lobes. All mutations happen on the server thread. */
    public static final class Scope {
        private final Set<Cell> hull=new HashSet<>();
        private final Map<ServerLevel,Set<BlockPos>> blocks=new IdentityHashMap<>();
        private final Set<BodyBase> pushed=Collections.newSetFromMap(new IdentityHashMap<>());
        private final Set<Entity> hurt=Collections.newSetFromMap(new IdentityHashMap<>());
        public boolean first(Entity entity) { return hurt.add(entity); }
    }

    private WavePassages passages;
    private Scope scope;
    private Outlet outlet;
    public List<Outlet> outlets() { return passages==null ? List.of() : passages.outlets(); }

    public void route(Scope scope, Outlet outlet, Predicate<Vec3> inside) {
        this.outlet=outlet;
        if (outlet==null) passages=WavePassages.find(world,center(),radius(),base,inside);
        if (outlet!=null || passages!=null) this.scope=scope;
    }

    private boolean dynamic;
    private final boolean wear = PhysicsRule.DAMAGE.on();

    private static final class Load {
        // Opposing forces can produce torque even when their net impulse is zero.
        final double[] faces = new double[12*4];
    }

    private record Cell(Piece piece, BlockPos local) {}

    // Several world samples of a rotated hull can refer to one local cell.
    private static final class Target {
        final BlockPos position;
        final BlockState state;
        final Cell cell;
        final double strength;
        boolean allowed = true, broken;
        double previous, dose;

        Target(BlockPos position, BlockState state, Cell cell, double strength) {
            this.position=position;
            this.state=state;
            this.cell=cell;
            this.strength=strength;
        }
    }

    private static final class Wall {
        final BodyBase owner;
        final Target target;
        final float transfer, damping;
        Wall(BodyBase owner, Target target, BlastMaterial material) {
            this.owner=owner;
            this.target=target;
            transfer=material==null ? 0 : (float)material.transfer();
            damping=material==null ? 1 : (float)(1-material.absorption());
        }
        boolean closed() { return target==null || !target.broken; }
    }

    public PressureWave(ServerLevel level, Entity source, Vec3 center, float radius, boolean fire, boolean destroy) {
        super(level,source,center.x,center.y,center.z,radius,fire,
                destroy ? BlockInteraction.DESTROY : BlockInteraction.KEEP);
        world=level;
        base=BlockPos.containing(center).offset(-16,-16,-16);
        steps=Math.min(15,(int)Math.ceil(radius*1.65)+2);
    }

    /** Supply potential contacts to NeoForge in world space, including occupied hull samples.
     * No changes to terrain or bodies until the filtered list has been read back. */
    public void prepare(Predicate<BlockPos> inside, float maxResistance, Function<BlockState,BlastMaterial> rule) {
        var nearby = new ArrayList<BodyBase>();
        Vec3 origin=center();
        for (var b : Backends.of(world).candidates(world,new AABB(origin,origin).inflate(16))) {
            if (!b.active() || !b.simulated()) continue;
            var fold=b.fold();
            if (b.bounds().inflate(16).contains(origin) || fold!=null &&
                    b.bounds().inflate(28).contains(fold.back().rigid(origin))) nearby.add(b);
        }
        dynamic=!nearby.isEmpty();
        var materials = new IdentityHashMap<BlockState,BlastMaterial>();
        var hulls = new HashMap<Cell,Target>();
        var sealed = new Wall(null,null,null);
        var pos = new BlockPos.MutableBlockPos();
        for (int z=-steps; z<=steps; z++) {
            int dy=steps-Math.abs(z);
            for (int y=-dy; y<=dy; y++) {
                int dx=dy-Math.abs(y);
                for (int x=-dx; x<=dx; x++) {
                    int i=ORIGIN+x+y*32+z*1024;
                    pos.setWithOffset(base,x+16,y+16,z+16);
                    if (!world.hasChunkAt(pos) || world.isOutsideBuildHeight(pos)
                            || outlet!=null && i!=ORIGIN && outlet.door.front(pos.getCenter())<0) {
                        walls[i]=sealed;
                        continue;
                    }
                    BlockState state=world.getBlockState(pos);
                    boolean solid=!state.getCollisionShape(world,pos).isEmpty();
                    BodyBase owner=null;
                    Cell cell=null;
                    if (!solid && !nearby.isEmpty()) {
                        Vec3 point=pos.getCenter();
                        for (BodyBase b:nearby) {
                            Vec3 localPoint=unfold(b,point);
                            if (localPoint==null || !b.bounds().contains(localPoint)) continue;
                            cell=pieceAt(b,localPoint);
                            if (cell==null && !modelAt(b,localPoint)) continue;
                            owner=b;
                            if (cell==null) {
                                walls[i]=new Wall(b,null,null);
                            } else state=cell.piece.get(cell.local);
                            solid=true;
                            break;
                        }
                        if (walls[i]!=null) continue;
                    }
                    if (state.isAir()) continue;
                    if (cell==null && !solid && (!interactsWithBlocks() || state.getFluidState().isSource())) continue;
                    BlastMaterial material=materials.computeIfAbsent(state,s -> {
                        var m = rule==null ? null : rule.apply(s);
                        return m==null ? BlastMaterial.of(s) : m;
                    });
                    float resistance=state.getBlock().getExplosionResistance();
                    Target target=null;
                    if (interactsWithBlocks() && (cell==null || wear) && inside.test(pos)
                            && !state.getFluidState().isSource() && resistance>=0 && resistance<=maxResistance
                            && state.getDestroySpeed(world,pos)>=0) {
                        BlockPos sample=pos.immutable();
                        target=cell==null ? null : hulls.get(cell);
                        if (target==null) {
                            target=new Target(sample,state,cell,Math.max(.05,resistance)*material.strength());
                            targets.add(target);
                            if (cell!=null) hulls.put(cell,target);
                        }
                        getToBlow().add(sample);
                    }
                    if (solid || target!=null) walls[i]=new Wall(owner,target,solid ? material : OPEN);
                }
            }
        }
    }

    private static final BlastMaterial OPEN=new BlastMaterial(1,0,1);
    private static Vec3 unfold(BodyBase b, Vec3 point) {
        var fold=b.fold();
        if (fold==null) return point;
        Vec3 seen=fold.seen(point,b.center());
        return fold.shown(seen).distanceToSqr(point)<1e-8 ? seen : null;
    }

    private static Cell pieceAt(BodyBase body, Vec3 point) {
        for (var piece:body.pieces()) {
            var cell=piece.cellAt(point);
            var state=piece.get(cell);
            if (!state.isAir() && !piece.shape.decorative.contains(state.getBlock())) return new Cell(piece,cell);
        }
        return null;
    }

    private static boolean modelAt(BodyBase body, Vec3 at) {
        Vec3 local=body.pose().local(at);
        for (var box : body.shape().boxes()) {
            Vec3 p=box.local().local(local), s=box.size();
            if (Math.abs(p.x)*2<=s.x && Math.abs(p.y)*2<=s.y && Math.abs(p.z)*2<=s.z) return true;
        }
        return false;
    }

    /** Only permitted samples can fail. Reject a hull cell if any of its candidate samples was vetoed. */
    public void resolve(double power, float dropChance, boolean cracksOnly, boolean gpu,
                        java.util.function.Consumer<Map<BlockPos,BlockState>> finish) {
        BitSet permitted=new BitSet(N);
        for (BlockPos p:getToBlow()) {
            int i=index(p);
            if (i>=0) permitted.set(i);
        }
        getToBlow().clear();
        for (int i=0;i<N;i++) {
            Wall w=walls[i];
            if (w!=null && w.target!=null && !permitted.get(i)) w.target.allowed=false;
        }
        for (Target t:targets) {
            if (!t.allowed || !valid(t)) { t.allowed=false; continue; }
            if (scope!=null && (t.cell==null ? scope.blocks.getOrDefault(world,Set.of()).contains(t.position)
                    : scope.hull.contains(t.cell))) { t.allowed=false; continue; }
            if (wear) t.previous=t.cell==null ? DamageStore.get(world,t.position)
                    : t.cell.piece.wear.get(t.cell.local.asLong());
        }
        if (gpu && passages==null && outlet==null && steps==15 && !dynamic && WaveGpu.offer(world,this,power,cracksOnly,result -> {
            boolean ok=result!=null && unpack(result,power,cracksOnly);
            WaveGpu.record(ok);
            if (!ok) simulate(power,cracksOnly);
            finish.accept(commit(dropChance));
        })) return;
        simulate(power,cracksOnly);
        finish.accept(commit(dropChance));
    }

    // Only inert terrain is eligible. No game objects cross the device boundary.
    void pack(java.nio.ByteBuffer b,int i,double power,boolean cracksOnly) {
        Wall w=walls[i];
        float threshold=Float.MAX_VALUE;
        if (w!=null && w.target!=null && w.target.allowed && !cracksOnly) {
            double needed=(1-w.target.previous)*w.target.strength/(power*4);
            if (needed<=1) threshold=Math.max(Math.nextUp(.0005f),(float)(needed*.5));
        }
        boolean solid=w!=null && i!=ORIGIN;
        b.putFloat(solid ? w.transfer : -1).putFloat(solid ? w.damping : 1).putFloat(threshold);
    }

    private boolean unpack(java.nio.ByteBuffer result,double power,boolean cracksOnly) {
        // Validate before touching any simulation state, so fallback cannot double-apply.
        for (int slot=0;slot<WaveGpu.CELLS.length;slot++) {
            float p=result.getFloat(slot*16+8), f=result.getFloat(slot*16+12);
            if (!(p>=0 && p<32 && f>=0 && f<=6) || f!=(int)f || slot==0 && p<1) return false;
            Wall w=walls[WaveGpu.CELLS[slot]];
            if (w!=null && w.target!=null && w.target.allowed && !cracksOnly) {
                double dose=Math.min(1,p*2)*power*4/w.target.strength;
                if (Math.abs(w.target.previous+dose-1)<1e-5) return false;
            }
        }
        for (int slot=0;slot<WaveGpu.CELLS.length;slot++) {
            int i=WaveGpu.CELLS[slot];
            peak[i]=result.getFloat(slot*16+8);
            direction[i]=(byte)result.getFloat(slot*16+12);
            Wall w=walls[i];
            if (w==null || w.target==null || !w.target.allowed) continue;
            double pressure=Math.min(1,peak[i]*2);
            if (pressure<=.001) continue;
            Target t=w.target;
            t.dose=pressure*power*4/t.strength;
            t.broken=!cracksOnly && t.previous+t.dose>=1;
        }
        return true;
    }

    private Map<BlockPos,BlockState> commit(float dropChance) {
        Map<BlockPos,BlockState> breaks=new HashMap<>();
        for (Target t:targets) {
            if (!t.allowed || !(t.dose>0) || !valid(t)) continue;
            if (scope!=null && (wear || t.broken)) {
                if (t.cell!=null) scope.hull.add(t.cell);
                else scope.blocks.computeIfAbsent(world,k -> new HashSet<>()).add(t.position);
            }
            if (t.cell==null && t.broken) {
                getToBlow().add(t.position);
                breaks.put(t.position,t.state);
            } else if (wear) {
                Piece piece=t.cell==null ? null : t.cell.piece;
                ServerLevel level=piece==null ? world : piece.level();
                BlockPos p=piece==null ? t.position : piece.at(t.cell.local);
                DamageStore.add(level,p,t.broken ? 1 : t.dose,t.broken ? 1 : .99,
                        t.broken && world.random.nextFloat()<dropChance);
            }
        }
        targets.clear();
        Arrays.fill(walls,null);
        return breaks;
    }

    private boolean valid(Target t) {
        if (!world.hasChunkAt(t.position) || !world.getWorldBorder().isWithinBounds(t.position)) return false;
        if (t.cell==null) return world.getBlockState(t.position)==t.state;
        Piece piece=t.cell.piece;
        if (piece.closed() || !piece.there() || piece.body().level()!=world || piece.get(t.cell.local)!=t.state) return false;
        Vec3 sample=unfold(piece.body(),t.position.getCenter());
        return sample!=null && piece.cellAt(sample).equals(t.cell.local);
    }

    private void simulate(double power, boolean cracksOnly) {
        float[] now=new float[N], old=new float[N];
        now[ORIGIN]=peak[ORIGIN]=outlet==null ? 1 : outlet.amplitude;
        boolean sourceOpen=outlet==null;
        var breaches=new ArrayList<Target>();
        for (int r=1;r<=steps;r++) {
            for (int z=-r;z<=r;z++) {
                int dy=r-Math.abs(z);
                for (int y=-dy;y<=dy;y++) {
                    int dx=dy-Math.abs(y);
                    for (int x=-dx;x<=dx;x++) {
                        int i=ORIGIN+x+y*32+z*1024;
                        Wall wall=walls[i];
                        boolean solid=(!sourceOpen || i!=ORIGIN) && wall!=null && wall.closed();
                        float transfer=solid ? wall.transfer : 1;
                        float sum=0, high=0, incident=0;
                        int face=0;
                        for (int d=0;d<6;d++) {
                            if (passages!=null && passages.cut(i*6+d)) {
                                if (!solid) passages.sample(i*6+d,now[i]);
                                sum-=now[i];
                                continue;
                            }
                            int n=i+OFF[d];
                            // +15 reaches coordinate 31. The exterior has zero incident pressure.
                            if (n<0 || n>=N) { sum-=transfer*now[i]; continue; }
                            Wall other=walls[n];
                            boolean blocked=(!sourceOpen || n!=ORIGIN) && other!=null && other.closed();
                            float link=blocked ? Math.min(transfer,other.transfer) : transfer;
                            sum+=link*(now[n]-now[i]);
                            float incoming=now[n]*link;
                            if (incoming>high) { high=incoming; face=d+1; }
                            if (solid && !blocked && now[n]>0) {
                                incident=Math.max(incident,now[n]);
                                if (wall.owner!=null && !wall.owner.still()) load(wall.owner,d,x,y,z,now[n]*(1-transfer));
                            }
                        }
                        float value=.96F*(2*now[i]-old[i]+.30F*sum);
                        if (solid) value*=wall.damping;
                        old[i]=value;
                        if (value>peak[i]) { peak[i]=value; direction[i]=(byte)face; }
                        if (incident>peak[i]) peak[i]=incident;
                        if (wall==null || !wall.closed()) continue;
                        Target t=wall.target;
                        if (t==null || !t.allowed) continue;
                        double pressure=Math.min(1,peak[i]*2);
                        if (pressure<=.001) continue;
                        double dose=pressure*power*4/t.strength;
                        // One peak dose per cell, independent of steps, faces and duplicate hull samples.
                        if (dose<=t.dose) continue;
                        if (!cracksOnly && t.previous+t.dose<1 && t.previous+dose>=1) breaches.add(t);
                        t.dose=dose;
                    }
                }
            }
            // Publish holes together: iteration order must not choose a propagation direction.
            for (Target t:breaches) t.broken=true;
            breaches.clear();
            float[] swap=old; old=now; now=swap;
        }
    }

    private void load(BodyBase body,int d,int x,int y,int z,double f) {
        if (f<=0) return;
        var fold=body.fold();
        boolean remote=fold!=null && fold.in().front(fold.seen(
                Vec3.atLowerCornerOf(base).add(x+16.5,y+16.5,z+16.5),body.center()))<0;
        double[] a=loads.computeIfAbsent(body,k -> new Load()).faces;
        int i=(remote ? 24 : 0)+d*4;
        a[i]+=f;
        a[i+1]+=(x+16.5)*f;
        a[i+2]+=(y+16.5)*f;
        a[i+3]+=(z+16.5)*f;
    }

    private int index(BlockPos pos) {
        int x=pos.getX()-base.getX(),y=pos.getY()-base.getY(),z=pos.getZ()-base.getZ();
        return (x|y|z)<0 || x>=32 || y>=32 || z>=32 ? -1 : x+y*32+z*1024;
    }

    public float pressure(BlockPos pos) {
        if (outlet!=null && outlet.door.front(pos.getCenter())<0) return 0;
        int i=index(pos);
        return i<0 ? 0 : Math.min(1,peak[i]*2);
    }

    public Vec3 flow(BlockPos pos, Vec3 fallback) {
        int i=index(pos);
        if (outlet!=null && i==ORIGIN) return outlet.door.normal();
        return switch (i<0 ? 0 : direction[i]) {
            case 1 -> new Vec3(1,0,0); case 2 -> new Vec3(-1,0,0);
            case 3 -> new Vec3(0,1,0); case 4 -> new Vec3(0,-1,0);
            case 5 -> new Vec3(0,0,1); case 6 -> new Vec3(0,0,-1);
            default -> fallback;
        };
    }

    public void push(double strength) {
        loads.forEach((body,l) -> {
            if (!body.active() || body.still() || body.level()!=world || scope!=null && !scope.pushed.add(body)) return;
            double[] a=l.faces;
            for (int i=0;i<a.length;i+=4) {
                int d=i/4%6;
                double w=a[i];
                if (w<=0) continue;
                Vec3 p=Vec3.atLowerCornerOf(base).add(a[i+1]/w,a[i+2]/w,a[i+3]/w);
                // d points from the wall toward incoming air, opposite to the impulse.
                double j=(d%2==0 ? w : -w)*strength;
                Vec3 impulse=new Vec3(d<2 ? j : 0, d==2 || d==3 ? j : 0, d>=4 ? j : 0);
                if (i>=24) {
                    var fold=body.fold();
                    if (fold==null) continue;
                    p=fold.back().rigid(p);
                    impulse=fold.back().rotate(impulse);
                }
                body.pushAt(p,impulse);
            }
        });
    }
}
