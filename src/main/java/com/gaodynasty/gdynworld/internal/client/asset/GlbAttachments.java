package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import java.util.LinkedHashMap;

/** Opaque main-view submissions. No entity, controller or mutable pose stack is retained. */
public final class GlbAttachments {
    private GlbAttachments() {}
    // Mount, model id and clip are already resolved into each instance.
    private record Key(GlbModel mesh,java.util.Map<String,com.gaodynasty.gdynworld.api.script.ScriptMaterial> materials,
                       ResourceLocation override,int light) {}
    private static final LinkedHashMap<Key,Group> groups=new LinkedHashMap<>();
    private static final PoseStack.Pose identity=new PoseStack().last();
    private static final Matrix4f[] roots=new Matrix4f[4096];
    private static int queued;
    public static boolean pending() { return queued!=0; }
    public static void discard() { groups.clear(); queued=0; }

    static void add(GlbModel mesh,ScriptModel def,ResourceLocation override,int light,
                    PoseStack.Pose pose,GlbModel.InstanceFrame sample,double seconds,GlbDebug.Row debug) {
        var key=new Key(mesh,def.materials(),override,light);
        Group group=groups.computeIfAbsent(key,k->new Group(def));
        if (debug!=null) { group.debug=debug; group.index=group.count; }
        if (roots[queued]==null) roots[queued]=new Matrix4f();
        group.add(roots[queued].set(pose.pose()),sample,seconds);
        if (++queued>=roots.length) com.gaodynasty.gdynworld.internal.client.fx.EntityBatch.flush();
    }

    public static void flush() {
        if (!pending()) return;
        try {
            for (var e:groups.entrySet()) e.getValue().draw(e.getKey());
        } finally { discard(); }
    }

    private static final class Group {
        final ScriptModel def;
        Group(ScriptModel def) { this.def=def; }
        Matrix4f[] roots=new Matrix4f[4];
        GlbModel.InstanceFrame[] frames=new GlbModel.InstanceFrame[4];
        int count,index;
        GlbDebug.Row debug;
        double seconds;

        void add(Matrix4f pose,GlbModel.InstanceFrame sample,double time) {
            if (count==roots.length) {
                roots=java.util.Arrays.copyOf(roots,2*count);
                frames=java.util.Arrays.copyOf(frames,2*count);
            }
            roots[count]=pose;
            frames[count++]=sample;
            seconds=time;
        }
        void draw(Key key) {
            for (int start=0;start<count;start+=256) {
                int n=Math.min(count-start,256);
                boolean singleCompute=n==1 && (frames[start].mix()>0 || !frames[start].rotations().isEmpty())
                        && GlbCompute.enabled() && key.mesh.ordered().length<=256;
                if ((n>1 || singleCompute) && key.mesh.drawAttachments(identity,def,key.override,key.light,seconds,
                        roots,frames,start,n)) {
                    if (debug!=null && index>=start && index<start+n) {
                        boolean computed=key.mesh.computed(index-start);
                        debug.path=n==1 ? (computed?"compute":"gpu") : (computed?"batch_compute":"batch");
                    }
                    continue;
                }
                PoseStack stack=new PoseStack();
                for (int i=start;i<start+n;i++) {
                    var p=stack.last();
                    p.pose().set(roots[i]);
                    roots[i].normal(p.normal());
                    key.mesh.drawAttachment(p,def,key.override,key.light,seconds,frames[i],i==index?debug:null);
                }
            }
        }
    }
}
