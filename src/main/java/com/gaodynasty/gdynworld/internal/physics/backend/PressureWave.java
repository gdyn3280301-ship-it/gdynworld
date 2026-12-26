package com.gaodynasty.gdynworld.internal.physics.backend;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.IdentityHashMap;

/** One transient, server-authoritative voxel wave. No client graphics context or chunk loads. */
public final class PressureWave extends Explosion {
    private static final int N = 32*32*32, ORIGIN = 16*1057;
    private static final int[] OFF = {-1,1,-32,32,-1024,1024};
    private final float[] peak = new float[N];
    private final byte[] direction = new byte[N];
    private final BlockPos base;
    private final IdentityHashMap<BodyBase, Load> loads = new IdentityHashMap<>();

    private static final class Load {
        double x,y,z,px,py,pz,weight;
    }

    public PressureWave(ServerLevel level, Entity source, Vec3 center, float radius, boolean fire, boolean destroy) {
        super(level,source,center.x,center.y,center.z,radius,fire,
                destroy ? BlockInteraction.DESTROY : BlockInteraction.KEEP);
        base = BlockPos.containing(center).offset(-16,-16,-16);
        var nearby = new ArrayList<BodyBase>();
        for (var b : Backends.of(level).all(level)) {
            if (b.active() && b.simulated() && b.bounds().inflate(16).contains(center)) nearby.add(b);
        }
        byte[] kind = new byte[N]; // unknown, open, solid
        BodyBase[] owner = nearby.isEmpty() ? null : new BodyBase[N];
        var pos = new BlockPos.MutableBlockPos();
        float[] now = new float[N], old = new float[N];
        now[ORIGIN] = peak[ORIGIN] = 1;
        kind[ORIGIN] = 1;
        // Courant number squared below 1/3. A hard face mirrors pressure (zero normal flow).
        int steps = Math.min(15, (int)Math.ceil(radius*1.65)+2);
        for (int t=0; t<steps; t++) {
            int r = t+1;
            for (int z=-r; z<=r; z++) {
                int dy = r-Math.abs(z);
                for (int y=-dy; y<=dy; y++) {
                    int dx = dy-Math.abs(y);
                    for (int x=-dx; x<=dx; x++) {
                        int i = ORIGIN+x+y*32+z*1024;
                        if (kind[i]==0) {
                            pos.setWithOffset(base,x+16,y+16,z+16);
                            boolean wall = !level.hasChunkAt(pos) || !level.getBlockState(pos).getCollisionShape(level,pos).isEmpty();
                            if (!wall && owner!=null) {
                                Vec3 point = pos.getCenter();
                                for (BodyBase b : nearby) if (occupies(b,point)) {
                                    owner[i]=b;
                                    wall=true;
                                    break;
                                }
                            }
                            kind[i]=(byte)(wall ? 2 : 1);
                        }
                    }
                }
            }
            for (int z=-r; z<=r; z++) {
                int dy=r-Math.abs(z);
                for (int y=-dy; y<=dy; y++) {
                    int dx=dy-Math.abs(y);
                    for (int x=-dx; x<=dx; x++) {
                        int i=ORIGIN+x+y*32+z*1024;
                        if (kind[i]==2) continue;
                        float sum=0, high=0;
                        int face=0;
                        for (int d=0; d<6; d++) {
                            int n=i+OFF[d];
                            // Outermost stencil at the last step has zero incoming pressure.
                            if (n<0 || n>=N) continue;
                            if (kind[n]==2) {
                                sum+=now[i];
                                if (now[i]>peak[n]) peak[n]=now[i];
                                if (owner!=null && owner[n]!=null && now[i]>0) {
                                    Load l=loads.computeIfAbsent(owner[n], k -> new Load());
                                    double f=now[i], signed=(d%2==0 ? -f : f);
                                    if (d<2) l.x+=signed;
                                    else if (d<4) l.y+=signed;
                                    else l.z+=signed;
                                    l.px+=(x+16.5)*f; l.py+=(y+16.5)*f; l.pz+=(z+16.5)*f; l.weight+=f;
                                }
                            } else {
                                sum+=now[n];
                                if (now[n]>high) { high=now[n]; face=d+1; }
                            }
                        }
                        float value=.96F*(2*now[i]-old[i]+.30F*(sum-6*now[i]));
                        old[i]=value;
                        if (value>peak[i]) { peak[i]=value; direction[i]=(byte)face; }
                    }
                }
            }
            float[] swap=old; old=now; now=swap;
        }
    }

    private boolean occupies(BodyBase body, Vec3 at) {
        if (!body.bounds().contains(at)) return false;
        for (var piece : body.pieces()) {
            var state=piece.get(piece.cellAt(at));
            if (!state.isAir() && !piece.shape.decorative.contains(state.getBlock())) return true;
        }
        Vec3 local=body.pose().local(at);
        for (var box : body.shape().boxes()) {
            Vec3 p=box.local().local(local), s=box.size();
            if (Math.abs(p.x)*2<=s.x && Math.abs(p.y)*2<=s.y && Math.abs(p.z)*2<=s.z) return true;
        }
        return false;
    }

    private int index(BlockPos pos) {
        int x=pos.getX()-base.getX(),y=pos.getY()-base.getY(),z=pos.getZ()-base.getZ();
        return (x|y|z)<0 || x>=32 || y>=32 || z>=32 ? -1 : x+y*32+z*1024;
    }

    public float pressure(BlockPos pos) {
        int i=index(pos);
        return i<0 ? 0 : Math.min(1,peak[i]*2);
    }

    public Vec3 flow(BlockPos pos, Vec3 fallback) {
        int i=index(pos);
        return switch (i<0 ? 0 : direction[i]) {
            case 1 -> new Vec3(1,0,0); case 2 -> new Vec3(-1,0,0);
            case 3 -> new Vec3(0,1,0); case 4 -> new Vec3(0,-1,0);
            case 5 -> new Vec3(0,0,1); case 6 -> new Vec3(0,0,-1);
            default -> fallback;
        };
    }

    public void push(double strength) {
        loads.forEach((body,l) -> {
            if (!body.active() || body.still()) return;
            Vec3 p=Vec3.atLowerCornerOf(base).add(l.px/l.weight,l.py/l.weight,l.pz/l.weight);
            body.pushAt(p,new Vec3(l.x,l.y,l.z).scale(strength));
        });
    }
}
