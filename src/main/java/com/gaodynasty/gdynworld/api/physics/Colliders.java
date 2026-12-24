package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.movement.Platforms;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;

import com.gaodynasty.gdynworld.internal.physics.movement.CollisionGlb;
import com.gaodynasty.gdynworld.internal.physics.movement.SurfaceBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Movement-only solids. Sizes are full block lengths, origins are box centres.
 * Use on the owning level thread. Shapes and poses are immutable, rotations are normalized XYZW.
 * Only explicitly registered geometry participates. No entity, block or save data is created. */
public final class Colliders {
    private Colliders() {}
    /** A real projectile hit on a moving surface. The block position is only a spatial hint.
     * Index follows shape boxes then meshes. Local coordinates are relative to the root at impact. */
    public static final class SurfaceHit extends net.minecraft.world.phys.BlockHitResult {
        public final long collider;
        public final int index;
        public final Vec3 local,normal;
        /** @param cell 打中的是船上的方块时是那一格的坐标，{@code face} 是它自己的面；不是就传 null */
        public SurfaceHit(long collider,int index,Vec3 point,Vec3 local,Vec3 normal,net.minecraft.core.BlockPos cell,net.minecraft.core.Direction face) {
            super(point,face!=null?face:net.minecraft.core.Direction.getNearest(normal.x,normal.y,normal.z),cell,false);
            this.collider=collider;
            this.index=index;
            this.local=local;
            this.normal=normal;
        }
    }

    public enum Motion { STATIC, KINEMATIC }

    public record Pose(Vec3 position, double x, double y, double z, double w) {
        public Pose(Vec3 p, Quaterniondc q) { this(p,q.x(),q.y(),q.z(),q.w()); }
        public Pose(Vec3 p) { this(p,0,0,0,1); }
        /** Pose of a child placed at {@code child} in this frame. */
        public Pose then(Pose child) { return new Pose(world(child.position),rotation().mul(child.rotation())); }
        public Pose {
            double n = Math.sqrt(x*x+y*y+z*z+w*w);
            if (!(n > 1e-10 && Double.isFinite(n) && position.lengthSqr() < 4e15))
                throw new IllegalArgumentException("Invalid collider transform");
            if (w < 0) n = -n;
            x/=n; y/=n; z/=n; w/=n;
        }
        public Quaterniond rotation() { return new Quaterniond(x,y,z,w); }
        public Vec3 rotate(Vec3 v) {
            double a=2*(y*v.z-z*v.y), b=2*(z*v.x-x*v.z), c=2*(x*v.y-y*v.x);
            return v.add(w*a+y*c-z*b,w*b+z*a-x*c,w*c+x*b-y*a);
        }
        public Vec3 world(Vec3 local) { return rotate(local).add(position); }
        public Vec3 local(Vec3 world) {
            var v=rotation().transformInverse(new org.joml.Vector3d(world.x-position.x,world.y-position.y,world.z-position.z));
            return new Vec3(v.x,v.y,v.z);
        }
        public Pose interpolate(Pose next, double t) {
            return new Pose(position.lerp(next.position,t),rotation().slerp(next.rotation(),t));
        }
    }

    /**
     * @param form 不是盒子的（球、胶囊、圆柱、凸包）是什么样，{@code size} 是包住它的盒子。不要自己造，用 {@link #sphere} 这些
     * @param skin 各面的摩擦和弹性，null = 用整个物体的。用 {@link #grip} 写
     */
    public record Box(Pose local, Vec3 size, @org.jetbrains.annotations.Nullable com.gaodynasty.gdynworld.internal.physics.solver.Form form,
                      @org.jetbrains.annotations.Nullable com.gaodynasty.gdynworld.internal.physics.solver.Skin skin) {
        public Box(Pose local, Vec3 size) { this(local,size,null,null); }
        /** 每个面都是这样。 */
        public Box grip(double friction, double bounce) {
            return new Box(local,size,form,com.gaodynasty.gdynworld.internal.physics.solver.Skin.all((float)friction,(float)bounce));
        }
        /** 只改一个面的摩擦，方向按盒子自己的。 */
        public Box grip(net.minecraft.core.Direction face, double friction) {
            var s=skin!=null?skin:com.gaodynasty.gdynworld.internal.physics.solver.Skin.all(-1,-1);
            return new Box(local,size,form,s.face(face.getAxis().ordinal()*2+(face.getAxisDirection()==net.minecraft.core.Direction.AxisDirection.POSITIVE?1:0),(float)friction));
        }
        /** 这个面自己的摩擦，没写过是 -1。 */
        public float grip(net.minecraft.core.Direction face) {
            return skin==null?-1:skin.friction(face.getAxis().ordinal()*2+(face.getAxisDirection()==net.minecraft.core.Direction.AxisDirection.POSITIVE?1:0));
        }
        public double volume() { return form!=null?form.volume:size.x*size.y*size.z; }
        public Box {
            if (!(Math.min(size.x,Math.min(size.y,size.z)) >= .001 &&
                    local.position.length()+size.length()*.5 <= 256))
                throw new IllegalArgumentException("Box must fit within 256 blocks of origin");
        }
    }
    public record Face(int a,int b,int c) {}

    /** Shared immutable indexed triangles. Hull faces are generated from the point cloud. */
    public static final class Mesh {
        private final List<Vec3> points;
        private final List<Face> faces;
        private final boolean convex;
        private Mesh(List<Vec3> vertices,List<Face> triangles,boolean hull) {
            if(vertices.size()<3 || vertices.size()>(hull?128:8192) || triangles.size()>8192)
                throw new IllegalArgumentException("Collision mesh vertex or face budget exceeded");
            points=List.copyOf(vertices);
            for(var v:points) if(!(v.lengthSqr()<=64*64))
                throw new IllegalArgumentException("Collision point outside 64 block radius");
            convex=hull;
            faces=hull?SurfaceBuilder.hull(points):List.copyOf(triangles);
            if(faces.isEmpty()) throw new IllegalArgumentException("Empty mesh");
            for(var f:faces) {
                if(Math.min(f.a,Math.min(f.b,f.c))<0 || Math.max(f.a,Math.max(f.b,f.c))>=points.size())
                    throw new IllegalArgumentException("Collision triangle index out of range");
                var a=points.get(f.a);
                if(points.get(f.b).subtract(a).cross(points.get(f.c).subtract(a)).lengthSqr()<1e-18)
                    throw new IllegalArgumentException("Degenerate collision triangle "+f);
            }
        }
        public List<Vec3> points() { return points; }
        public List<Face> faces() { return faces; }
        public boolean convex() { return convex; }
    }
    public record Shape(List<Box> boxes,List<Mesh> meshes) {
        public Shape {
            boxes=List.copyOf(boxes);
            meshes=List.copyOf(meshes);
            if(boxes.size()+meshes.size()>64 ||
                    meshes.stream().mapToInt(s->s.points.size()).sum()>8192 ||
                    meshes.stream().mapToInt(s->s.faces.size()).sum()>8192)
                throw new IllegalArgumentException("Shape budget: 64 parts, 8192 points and 8192 triangles");
        }
        public Shape(List<Box> boxes) { this(boxes,List.of()); }
        /** 摩擦（默认跟整个刚体，冰约 0.05，橡胶约 1）和弹性，只对刚体有用。 */
        public Shape grip(double friction, double bounce) {
            return new Shape(com.gaodynasty.gdynworld.internal.physics.Forms.solid(this).boxes().stream().map(b->b.grip(friction,bounce)).toList());
        }
        /** 只改一个面，方向按形状自己的。 */
        public Shape grip(net.minecraft.core.Direction face, double friction) {
            return new Shape(com.gaodynasty.gdynworld.internal.physics.Forms.solid(this).boxes().stream().map(b->b.grip(face,friction)).toList());
        }
        /** 整个挪到 {@code at}，拼复合形状用。 */
        public Shape moved(Pose at) {
            if(!meshes.isEmpty()) return com.gaodynasty.gdynworld.internal.physics.Forms.solid(this).moved(at);
            return new Shape(boxes.stream().map(b->new Box(at.then(b.local),b.size,b.form,b.skin)).toList());
        }
        /** Only for rigid bodies made of blocks. */
        public static final Shape NONE=new Shape(List.of());
    }
    /** Double-sided shell, coordinates in blocks relative to the collider root. */
    public static Shape mesh(List<Vec3> points,List<Face> faces) {
        return new Shape(List.of(),List.of(new Mesh(points,faces,false)));
    }
    /** 球。 */
    public static Shape sphere(double radius) {
        return compound(com.gaodynasty.gdynworld.internal.physics.Forms.of(new double[3],radius));
    }
    /** 胶囊，竖着（沿 Y）；{@code height} 是连两头圆顶一起的总高。 */
    public static Shape capsule(double radius,double height) {
        double h=height/2-radius;
        if(!(h>1e-3)) throw new IllegalArgumentException("A capsule must be taller than it is wide");
        return compound(com.gaodynasty.gdynworld.internal.physics.Forms.of(new double[]{0,-h,0,0,h,0},radius));
    }
    /** 圆柱，竖着（沿 Y），按十六棱柱算。 */
    public static Shape cylinder(double radius,double height) {
        double[] p=new double[96];
        for(int i=0;i<16;i++) for(int s=0;s<2;s++) {
            int o=(i*2+s)*3;
            p[o]=Math.cos(i*Math.PI/8)*radius; p[o+1]=(s-.5)*height; p[o+2]=Math.sin(i*Math.PI/8)*radius;
        }
        return compound(com.gaodynasty.gdynworld.internal.physics.Forms.of(p,0));
    }
    /** Solid convex hull of 4..128 non-coplanar local points. Rigid bodies take at most 64. */
    public static Shape convex(List<Vec3> points) {
        return new Shape(List.of(),List.of(new Mesh(points,List.of(),true)));
    }
    public static Shape combine(Shape... parts) {
        List<Box> boxes=new ArrayList<>();
        List<Mesh> meshes=new ArrayList<>();
        for(var part:parts) { boxes.addAll(part.boxes); meshes.addAll(part.meshes); }
        return new Shape(boxes,meshes);
    }
    /** Rows increase towards +Z, columns towards +X. Y samples are offsets from origin. */
    public static Shape heightfield(Vec3 origin,double spacing,double[][] samples) {
        return SurfaceBuilder.heightfield(origin,spacing,samples);
    }
    /** Parse once during setup. World-space GLB bind pose, Y up, 1 unit = 1 block. */
    public static Shape fromGlb(byte[] glb) { return CollisionGlb.decode(glb); }
    /** Single named rigid part in model bind space (parent transforms included). */
    public static Shape fromGlb(byte[] glb,String node) {
        return CollisionGlb.decode(glb,Objects.requireNonNull(node));
    }
    public static Shape fromGlb(String asset) { return CollisionGlb.asset(asset); }
    /** 模型里名字以 {@code TRG_} 开头的感应区，键是后面那段名字，坐标同 {@link #fromGlb}。拿去给 {@code Bodies.sensor}。长方体按盒子算，别的按凸包。 */
    public static java.util.Map<String,Shape> triggers(String asset) { return CollisionGlb.triggers(asset); }
    public static Shape box(double x, double y, double z) {
        return compound(new Box(new Pose(Vec3.ZERO),new Vec3(x,y,z)));
    }
    /** Pure OBB test in a common coordinate system (blocks). Touching faces are allowed. */
    public static boolean overlaps(Pose a,Box first,Pose b,Box second) {
        if(first.form!=null || second.form!=null) return com.gaodynasty.gdynworld.internal.physics.backend.Probe.overlaps(a,first,b,second);
        return com.gaodynasty.gdynworld.internal.physics.movement.BlockSweep.overlaps(a,first,b,second);
    }

    public static Shape compound(Box... parts) { return new Shape(List.of(parts)); }

    public interface Collider extends Handle {
        long id();
        Pose pose();
        /** Queue the last target for next level pre-tick. A blocked move leaves pose unchanged.
         * Use pose() as the committed state. STATIC rejects motion. */
        void moveTo(Pose target);
        /** Sample this node now, after updating the parent chain. Does not retain the node. */
        default void moveTo(SpatialNode node) {
            moveTo(new Pose(node.worldPosition(),node.worldRotation(new Quaterniond())));
        }
        /** Server thread, current committed pose. Queries reuse this collider's geometry;
         * neither method enqueues a motion nor retains the filter. See BlockMotion. */
        BlockMotion.Result sweep(Vec3 delta, BlockMotion.Options options);
        BlockMotion.Result slide(Vec3 delta, BlockMotion.Options options);
        /** Optional rigid-engine surface, attached until this collider closes. Server thread only.
         * Local grid positions are block corners relative to localOrigin. States are copied, never
         * placed or read from the world. Returns false when Sable Rapier is absent. */
        boolean addRigidSurface(Pose localOrigin, java.util.Map<net.minecraft.core.BlockPos,
                net.minecraft.world.level.block.state.BlockState> blocks);
        boolean blocked();
    }

    /** Owned by this script, automatically removed on detach, replacement or level unload. */
    public static Collider create(ScriptBase owner, ServerLevel level, Shape shape, Pose pose, Motion motion) {
        if(shape.boxes().isEmpty() && shape.meshes().isEmpty()) throw new IllegalArgumentException("Empty shape");
        return Platforms.create(Objects.requireNonNull(owner),level,shape,
                Objects.requireNonNull(pose),Objects.requireNonNull(motion));
    }

    /** Client render thread, partial tick in [0,1]. Null outside tracking range. */
    public static Pose sample(Level level, long id, float partial) {
        return Platforms.sample(level,id,partial);
    }
}
