package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders.*;
import com.gaodynasty.gdynworld.api.physics.BlockMotion;
import net.minecraft.world.phys.Vec3;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import java.util.*;

final class Platform implements Collider {
    final long id;
    final Shape shape;
    final Motion motion;
    double radius;
    final MeshIndex[] meshes;
    final Set<ServerPlayer> viewers = new HashSet<>();
    final Platforms world;
    ScriptBase owner;
    private final List<SableSurface> surfaces=new ArrayList<>();
    Pose pose,previous,target;
    /** 刚体的表面每刻都动，碰到哪个盒子才展开哪个。 */
    private Solid[] solids;
    /** 所有盒子：刚体的包括身上的方块，会变。 */
    private List<Box> boxes;
    /** 每个盒子在自己坐标里的包围盒（6 个数），和总的。 */
    private double[] reach;
    private final double[] whole=new double[6];
    /** 刚体的表面：不单独发包，玩家由自己的客户端算，挡不住也照样过去。 */
    final boolean body;
    /** 这个刚体发给客户端用的编号，不是刚体就是 -1。 */
    int net=-1;
    /** 从传送门里露出来的那半（{@link Platforms#half}）。 */
    boolean half;
    AABB bounds;
    long revision, changedAt;
    long projectileTick=Long.MIN_VALUE;
    ArrayDeque<PlatformPayload> incoming;
    boolean blocked, closed, trackingDirty=true;

    Platform(Platforms world, ScriptBase owner,long id,Shape shape,Pose pose,Motion motion) {
        this(world,owner,id,shape,pose,motion,false);
    }
    Platform(Platforms world, ScriptBase owner,long id,Shape shape,Pose pose,Motion motion,boolean body) {
        this.body=body;
        this.world=world;
        this.owner=owner;
        this.id=id;
        this.shape=shape;
        this.motion=motion;
        meshes=shape.meshes().stream().map(MeshIndex::shared).toArray(MeshIndex[]::new);
        boxes(shape.boxes());
        previous=this.pose=pose;
        install(pose,body?null:geometry(pose));
    }
    private void boxes(List<Box> list) {
        boxes=list;
        reach=new double[list.size()*6];
        java.util.Arrays.fill(whole,0,3,1e300);
        java.util.Arrays.fill(whole,3,6,-1e300);
        double r=0;
        int o=0;
        for(var box:list) {
            var l=box.local();
            var c=l.position();
            var h=box.size().scale(.5);
            var u=l.rotate(new Vec3(h.x,0,0));
            var v=l.rotate(new Vec3(0,h.y,0));
            var w=l.rotate(new Vec3(0,0,h.z));
            double x=Math.abs(u.x)+Math.abs(v.x)+Math.abs(w.x), y=Math.abs(u.y)+Math.abs(v.y)+Math.abs(w.y), z=Math.abs(u.z)+Math.abs(v.z)+Math.abs(w.z);
            double[] b={c.x-x,c.y-y,c.z-z,c.x+x,c.y+y,c.z+z};
            System.arraycopy(b,0,reach,o,6);
            for(int k=0;k<3;k++) { whole[k]=Math.min(whole[k],b[k]); whole[k+3]=Math.max(whole[k+3],b[k+3]); }
            r=Math.max(r,c.length()+h.length());
            o+=6;
        }
        for(var mesh:meshes) r=Math.max(r,mesh.radius);
        radius=r;
    }
    /** 刚体身上的盒子变了（放了方块、零件掉了）。 */
    void reshape(List<Box> list) {
        AABB old=bounds;
        boxes(list);
        solids=null;
        bounds=extent(pose);
        world.reindex(this,old);
    }
    int count() { return boxes.size()+meshes.length; }
    /** 碰得到这个范围（世界坐标）的盒子，按编号。 */
    int[] near(Pose p,AABB area) {
        int n=boxes.size();
        if(!body || n<=8) return java.util.stream.IntStream.range(0,count()).toArray();
        var c=p.local(area.getCenter());
        double hx=area.getXsize()/2, hy=area.getYsize()/2, hz=area.getZsize()/2;
        // 世界的轴在自己坐标里的方向
        var q=new Pose(Vec3.ZERO,-p.x(),-p.y(),-p.z(),p.w());
        var u=q.rotate(new Vec3(hx,0,0));
        var v=q.rotate(new Vec3(0,hy,0));
        var w=q.rotate(new Vec3(0,0,hz));
        double x=Math.abs(u.x)+Math.abs(v.x)+Math.abs(w.x)+1e-6, y=Math.abs(u.y)+Math.abs(v.y)+Math.abs(w.y)+1e-6, z=Math.abs(u.z)+Math.abs(v.z)+Math.abs(w.z)+1e-6;
        int[] out=new int[8];
        int k=0;
        for(int i=0,o=0;i<n;i++,o+=6) {
            if(reach[o]>c.x+x || reach[o+3]<c.x-x || reach[o+1]>c.y+y || reach[o+4]<c.y-y || reach[o+2]>c.z+z || reach[o+5]<c.z-z) continue;
            if(k==out.length) out=java.util.Arrays.copyOf(out,k*2);
            out[k++]=i;
        }
        return java.util.Arrays.copyOf(out,k);
    }
    /** 只读查询。把扫掠范围逆变换一次，直接遍历命中的子盒，不构建索引/几何临时数组。 */
    void sweepInto(AABB box,Vec3 delta,Solid.Hit scratch,Solid.Hit best) {
        int n=count();
        boolean filter=body && boxes.size()>8;
        double x0=0,y0=0,z0=0,x1=0,y1=0,z1=0;
        if(filter) {
            double x=pose.x(), y=pose.y(), z=pose.z(), w=pose.w();
            double a=1-2*(y*y+z*z), b=2*(x*y+w*z), c=2*(x*z-w*y);
            double d=2*(x*y-w*z), e=1-2*(x*x+z*z), f=2*(y*z+w*x);
            double g=2*(x*z+w*y), h=2*(y*z-w*x), k=1-2*(x*x+y*y);
            Vec3 origin=pose.position();
            double dx=(box.minX+box.maxX+delta.x)*.5-origin.x;
            double dy=(box.minY+box.maxY+delta.y)*.5-origin.y;
            double dz=(box.minZ+box.maxZ+delta.z)*.5-origin.z;
            double hx=(box.getXsize()+Math.abs(delta.x))*.5+1e-6;
            double hy=(box.getYsize()+Math.abs(delta.y))*.5+1e-6;
            double hz=(box.getZsize()+Math.abs(delta.z))*.5+1e-6;
            double cx=a*dx+b*dy+c*dz, cy=d*dx+e*dy+f*dz, cz=g*dx+h*dy+k*dz;
            double rx=Math.abs(a)*hx+Math.abs(b)*hy+Math.abs(c)*hz+1e-6;
            double ry=Math.abs(d)*hx+Math.abs(e)*hy+Math.abs(f)*hz+1e-6;
            double rz=Math.abs(g)*hx+Math.abs(h)*hy+Math.abs(k)*hz+1e-6;
            x0=cx-rx; x1=cx+rx; y0=cy-ry; y1=cy+ry; z0=cz-rz; z1=cz+rz;
        }
        for(int i=0,o=0;i<n;i++,o+=6) {
            if(filter && i<boxes.size() && (reach[o]>x1 || reach[o+3]<x0 || reach[o+1]>y1
                    || reach[o+4]<y0 || reach[o+2]>z1 || reach[o+5]<z0)) continue;
            var hit=solid(i).sweep(box,delta,scratch);
            if(hit==null || hit.depth()>0 && hit.normal().dot(delta)>=0) continue;
            if(hit.time()<best.time() || hit.time()==best.time() && hit.normal().y>best.normal().y)
                best.set(hit.time(),hit.normal(),hit.depth());
        }
    }

    Solid solid(int i) {
        if(solids==null) {
            if(!body) solids=geometry(pose);
            else solids=new Solid[count()];
        }
        if(solids[i]==null) solids[i]=new Solid(pose,boxes.get(i));
        return solids[i];
    }
    /** 这个范围附近的，现在的位置。 */
    Solid[] solids(AABB area) {
        if(!body) return solids();
        int[] pick=near(pose,area);
        var out=new Solid[pick.length];
        for(int i=0;i<pick.length;i++) out[i]=solid(pick[i]);
        return out;
    }
    Solid[] solids() {
        for(int i=count()-1;i>=0;i--) solid(i);
        return solids;
    }
    /** 放在 p 时的样子，只要 pick 里的。 */
    Solid[] geometry(Pose p,int[] pick) {
        if(!body) return geometry(p);
        var out=new Solid[pick.length];
        for(int i=0;i<pick.length;i++) out[i]=new Solid(p,boxes.get(pick[i]));
        return out;
    }
    Solid[] geometry(Pose p) {
        Solid[] result=new Solid[count()];
        int i=0;
        for(var box:boxes) { result[i]=new Solid(p,box,solids==null?null:solids[i]); i++; }
        for(var mesh:meshes) {
            result[i]=new Solid(p,mesh,solids==null?null:solids[i]);
            i++;
        }
        return result;
    }
    void install(Pose p,Solid[] next) {
        AABB old=bounds;
        previous=pose;
        pose=p;
        solids=next;
        if(next!=null) {
            bounds=next[0].bounds;
            for(int i=1;i<next.length;i++) bounds=bounds.minmax(next[i].bounds);
        } else bounds=extent(p);
        changedAt=world.clock();
        world.reindex(this,old);
        for(var surface:surfaces) surface.move(p);
    }
    /** 只有盒子的形状的包围盒。 */
    private AABB extent(Pose p) {
        if(boxes.isEmpty()) return new AABB(p.position(),p.position());
        var c=p.world(new Vec3((whole[0]+whole[3])/2,(whole[1]+whole[4])/2,(whole[2]+whole[5])/2));
        var u=p.rotate(new Vec3((whole[3]-whole[0])/2,0,0));
        var v=p.rotate(new Vec3(0,(whole[4]-whole[1])/2,0));
        var w=p.rotate(new Vec3(0,0,(whole[5]-whole[2])/2));
        double x=Math.abs(u.x)+Math.abs(v.x)+Math.abs(w.x), y=Math.abs(u.y)+Math.abs(v.y)+Math.abs(w.y), z=Math.abs(u.z)+Math.abs(v.z)+Math.abs(w.z);
        return new AABB(c.x-x,c.y-y,c.z-z,c.x+x,c.y+y,c.z+z);
    }
    @Override public long id(){ return id; }
    @Override public Pose pose(){ return pose; }
    @Override public boolean active(){ return !closed; }
    @Override public BlockMotion.Result sweep(Vec3 delta,BlockMotion.Options options) {
        return BlockSweep.query(this,delta,options,false);
    }
    @Override public BlockMotion.Result slide(Vec3 delta,BlockMotion.Options options) {
        return BlockSweep.query(this,delta,options,true);
    }
    @Override public boolean addRigidSurface(Pose local, Map<net.minecraft.core.BlockPos,
            net.minecraft.world.level.block.state.BlockState> blocks) {
        world.checkThread();
        if(closed || !(world.level instanceof net.minecraft.server.level.ServerLevel level))
            throw new IllegalStateException("Expected active server collider");
        if(!com.gaodynasty.gdynworld.internal.physics.SableBodies.available(level)) return false;
        if(surfaces.size()>=16) throw new IllegalArgumentException("Too many rigid surfaces");
        surfaces.add(new SableSurface(level,pose,local,blocks));
        return true;
    }
    @Override public boolean blocked(){ return blocked; }
    @Override public void moveTo(Pose p) {
        world.checkThread();
        if(closed || motion!=Motion.KINEMATIC) throw new IllegalStateException("Inactive or static collider");
        target=Objects.requireNonNull(p);
        world.pending.add(this);
    }
    @Override public void close() {
        if(closed) return;
        world.checkThread();
        closed=true;
        world.remove(this);
        for(var surface:surfaces) surface.close();
        surfaces.clear();
        if(owner!=null) {
            owner.disown(this);
            owner=null;
        }
        for(var p:viewers) if(p.level()==world.level && !p.isRemoved()) PlatformPayload.remove(p,this);
        viewers.clear();
    }
}
