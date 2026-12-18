package com.gaodynasty.gdynworld.api.physics;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

import java.util.ArrayList;

/** 单线程场景节点。长度单位为格。只合成位置和朝向，外观缩放不影响物理空间。 */
public final class SpatialNode {
    private SpatialNode parent;
    private final ArrayList<SpatialNode> children=new ArrayList<>();
    private final Quaterniond local=new Quaterniond(), world=new Quaterniond();
    private final Vector3d scratch=new Vector3d();
    private final Quaterniond sampled=new Quaterniond();
    private Vec3 offset=Vec3.ZERO, position=Vec3.ZERO;
    private boolean dirty=true;
    private long revision;

    public SpatialNode parent() { return parent; }
    public long localRevision() { return revision; }
    public Vec3 offset() { return offset; }
    public Quaterniond rotation(Quaterniond out) { return out.set(local); }
    public Vec3 worldPosition() { resolve(); return position; }
    public Quaterniond worldRotation(Quaterniond out) { resolve(); return out.set(world); }

    public SpatialNode local(Vec3 translation,Quaterniondc rotation) {
        if(!Double.isFinite(translation.lengthSqr()) || !Double.isFinite(rotation.lengthSquared())
                || rotation.lengthSquared()<1e-20) throw new IllegalArgumentException("Invalid transform");
        if(!offset.equals(translation) || !local.equals(rotation)) {
            offset=translation;
            local.set(rotation).normalize();
            revision++;
            invalidate();
        }
        return this;
    }

    /** 读取物理世界姿态，相对父节点反算局部姿态。不会驱动物理或创建约束。 */
    public SpatialNode follow(RigidBodies.Box body) {
        var rot=body.orientation(sampled);
        var pos=body.position();
        if(parent==null) return local(pos,rot);
        parent.resolve();
        return local(parent.toLocal(pos),rot.premul(new Quaterniond(parent.world).invert()));
    }

    /** next 为 null 时脱离父节点。keepWorld 决定保留世界变换还是局部变换。 */
    public SpatialNode reparent(SpatialNode next,boolean keepWorld) {
        if(parent==next) return this;
        for(var p=next;p!=null;p=p.parent) if(p==this) throw new IllegalArgumentException("Spatial cycle");
        if(keepWorld) {
            resolve();
            if(next==null) {
                offset=position;
                local.set(world);
            } else {
                offset=next.toLocal(position);
                local.set(next.world).invert().mul(world).normalize();
            }
        }
        if(parent!=null) parent.children.remove(this);
        parent=next;
        if(next!=null) next.children.add(this);
        revision++;
        invalidate();
        return this;
    }

    public Vec3 toWorld(Vec3 point) {
        resolve();
        world.transform(scratch.set(point.x,point.y,point.z));
        return position.add(scratch.x,scratch.y,scratch.z);
    }

    public Vec3 toLocal(Vec3 point) {
        resolve();
        world.transformInverse(scratch.set(point.x-position.x,point.y-position.y,point.z-position.z));
        return new Vec3(scratch.x,scratch.y,scratch.z);
    }

    private void invalidate() {
        if(dirty) return;
        dirty=true;
        for(int i=0;i<children.size();i++) children.get(i).invalidate();
    }

    private void resolve() {
        if(!dirty) return;
        if(parent==null) {
            position=offset;
            world.set(local);
        } else {
            position=parent.toWorld(offset);
            world.set(parent.world).mul(local).normalize();
        }
        dirty=false;
    }
}
