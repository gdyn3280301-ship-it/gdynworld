package com.gaodynasty.gdynworld.internal.client.asset;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;
import java.util.HashMap;
import java.util.Map;

/**
 * Render-thread attachment transforms for the current player draw only.
 * These include the actual pose stack, selected LOD and animated GLB node.
 * Unlike world-space sockets there is no camera inversion or last-frame fallback.
 */
public final class GlbNodes {
    private GlbNodes() {}

    private static final class Slot {
        int references;
        long pass;
        final Matrix4f pose=new Matrix4f();
    }
    private static final Map<String,Map<String,Slot>> slots=new HashMap<>();
    private static LivingEntity current;
    private static long pass;

    /** Called at registration, never from a per-frame loop. */
    public static Runnable request(String id,String node) {
        if(id.isBlank() || id.length()>160 || node.isBlank() || node.length()>128)
            throw new IllegalArgumentException("Invalid GLB attachment or node name");
        var group=slots.computeIfAbsent(id,key->new HashMap<>());
        var slot=group.computeIfAbsent(node,key->new Slot());
        slot.references++;
        return new Runnable() {
            private boolean released;
            @Override public void run() {
                if(released) return;
                released=true;
                if(--slot.references==0) group.remove(node,slot);
                if(group.isEmpty()) slots.remove(id,group);
            }
        };
    }

    public static void begin(LivingEntity player) {
        current=player;
        pass++;
    }

    public static void end() { current=null; }
    public static long pass(LivingEntity entity) { return current!=null && current==entity?pass:0; }

    static boolean needs(net.minecraft.world.entity.LivingEntity entity,String id) { return current==entity && slots.containsKey(id); }

    static void capture(LivingEntity player,String id,Matrix4f model,GlbModel mesh) {
        if(current!=player || current==null) return;
        var group=slots.get(id);
        if(group==null) return;
        for(var entry:group.entrySet()) {
            var slot=entry.getValue();
            slot.pass=0;
            var node=mesh.nodeMatrix(entry.getKey());
            if(node!=null && compose(slot.pose,model,node)) slot.pass=pass;
        }
    }

    static boolean compose(Matrix4f dest,Matrix4f model,Matrix4f node) {
        model.mul(node,dest);
        float determinant=dest.determinant3x3();
        return dest.isFinite() && Float.isFinite(determinant) && Math.abs(determinant)>1e-12f;
    }

    public static boolean apply(LivingEntity player,String id,String node,PoseStack stack) {
        if(current==null || current!=player) return false;
        var group=slots.get(id);
        if(group==null) return false;
        var slot=group.get(node);
        if(slot==null || slot.pass!=pass) return false;
        stack.setIdentity();
        stack.mulPose(slot.pose);
        return true;
    }
}
