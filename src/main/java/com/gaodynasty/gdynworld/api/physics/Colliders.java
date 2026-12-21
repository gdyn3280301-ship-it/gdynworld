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
        public SurfaceHit(long collider,int index,Vec3 point,Vec3 local,Vec3 normal) {
            super(point,net.minecraft.core.Direction.getNearest(normal.x,normal.y,normal.z),
                    net.minecraft.core.BlockPos.containing(point),false);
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

    public record Box(Pose local, Vec3 size) {
        public Box {
            if (!(Math.min(size.x,Math.min(size.y,size.z)) >= .001 &&
                    local.position.length()+size.length()*.5 <= 64))
                throw new IllegalArgumentException("Box must fit within 64 blocks of origin");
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
            if(boxes.size()+meshes.size()<1 || boxes.size()+meshes.size()>64 ||
                    meshes.stream().mapToInt(s->s.points.size()).sum()>8192 ||
                    meshes.stream().mapToInt(s->s.faces.size()).sum()>8192)
                throw new IllegalArgumentException("Shape budget: 1..64 parts, 8192 points and 8192 triangles");
        }
        public Shape(List<Box> boxes) { this(boxes,List.of()); }
    }
    /** Double-sided shell, coordinates in blocks relative to the collider root. */
    public static Shape mesh(List<Vec3> points,List<Face> faces) {
        return new Shape(List.of(),List.of(new Mesh(points,faces,false)));
    }
    /** Solid convex hull of 4..128 non-coplanar local points. */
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
    public static Shape box(double x, double y, double z) {
        return compound(new Box(new Pose(Vec3.ZERO),new Vec3(x,y,z)));
    }
    /** Pure OBB test in a common coordinate system (blocks). Touching faces are allowed. */
    public static boolean overlaps(Pose a,Box first,Pose b,Box second) {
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
        return Platforms.create(Objects.requireNonNull(owner),level,Objects.requireNonNull(shape),
                Objects.requireNonNull(pose),Objects.requireNonNull(motion));
    }

    /** Client render thread, partial tick in [0,1]. Null outside tracking range. */
    public static Pose sample(Level level, long id, float partial) {
        return Platforms.sample(level,id,partial);
    }
}
