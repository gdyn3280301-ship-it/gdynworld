package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.gaodynasty.gdynworld.api.script.client.GlbAnimation.Target;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.HashMap;
import java.util.function.Predicate;

/** Render-thread only. Each drawParts call (including secondary views) has a distinct generation. */
public final class GlbModelLinks {
    private GlbModelLinks() {}
    private static final ScriptOwner.Tags<String> owners=ScriptOwner.Tags.byKey();
    private static final HashMap<String,Link> children=new HashMap<>();
    private static final HashMap<String,HashMap<String,Link>> parents=new HashMap<>();
    private static long generation;

    public static final class Link {
        final String parent;
        final Target node;
        final Matrix4f adjustment,pose=new Matrix4f();
        long captured;

        Link(String parent,Target node,Matrix4f adjustment) {
            this.parent=parent;
            this.node=node;
            this.adjustment=adjustment;
        }
        public boolean apply(PoseStack stack,long pass) {
            if(pass==0 || captured!=pass) return false;
            stack.setIdentity();
            stack.mulPose(pose);
            return true;
        }
    }

    public static void bind(String child,String parent,Target node,double x,double y,double z,
                            double rx,double ry,double rz) {
        if(child.equals(parent) || parents.containsKey(child) || children.containsKey(parent))
            throw new IllegalArgumentException("GLB model links support one level only");
        // Convert the child's MC attachment axes back to glTF before its own ROOT flip.
        var adjustment=new Matrix4f().translation((float)x,(float)y,(float)z)
                .rotate(new Quaternionf().rotationZYX((float)Math.toRadians(rz%360),
                        (float)Math.toRadians(ry%360),(float)Math.toRadians(rx%360)))
                .scale(1,-1,-1);
        var link=new Link(parent,node,adjustment);
        remove(child);
        children.put(owners.tag(child),link);
        parents.computeIfAbsent(parent,k->new HashMap<>()).put(child,link);
    }
    public static void remove(String child) {
        owners.forget(child);
        var old=children.remove(child);
        if(old==null) return;
        var group=parents.get(old.parent);
        group.remove(child);
        if(group.isEmpty()) parents.remove(old.parent);
    }
    public static void purge(Predicate<Class<?>> stale) { owners.purge(stale,GlbModelLinks::remove); }
    public static void clear() { owners.clear(); children.clear(); parents.clear(); }
    public static long begin() { return children.isEmpty()?0:++generation; }
    public static Link get(String child) { return children.get(child); }

    static boolean needs(net.minecraft.world.entity.LivingEntity entity,String id) { return parents.containsKey(id); }

    static void capture(String id,Matrix4f model,GlbModel mesh) {
        if(parents.isEmpty()) return;
        var group=parents.get(id);
        if(group==null) return;
        for(var link:group.values()) {
            var names=link.node.names();
            for(int i=0;i<names.size();i++) {
                var node=mesh.nodeMatrix(names.get(i));
                if(node!=null && GlbNodes.compose(link.pose,model,node)) {
                    link.pose.mul(link.adjustment);
                    link.captured=generation;
                    break;
                }
            }
        }
    }
}
