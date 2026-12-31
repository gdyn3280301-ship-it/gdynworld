package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.client.ClientBones.Socket;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Render thread only. Requests are scoped to one entity instance, attachment and named node. */
@EventBusSubscriber(modid="gdynworld",value=Dist.CLIENT)
public final class GlbSockets {
    private GlbSockets() {}
    private record Key(String id,String node) {}
    private static final class Point {
        long requested;
        long captured=-10;
        Socket value;
    }
    private static final class Capture {
        final Map<Key,Point> points=new HashMap<>();
        final Matrix4f inverse=new Matrix4f();
        Vec3 feet;
        long frame=-1;
    }
    private static final Map<LivingEntity,Capture> requests=new WeakHashMap<>();
    private static long current;

    public static void frame(long frame) {
        current=frame;
        if(frame%60==0) requests.values().removeIf(c->{
            c.points.values().removeIf(p->frame-p.requested>60);
            return c.points.isEmpty();
        });
    }
    public static void clear() { requests.clear(); }

    public static Socket request(LivingEntity entity,String id,String node,long frame) {
        var capture=requests.computeIfAbsent(entity,k->new Capture());
        var point=capture.points.computeIfAbsent(new Key(id,node),k->new Point());
        point.requested=frame;
        return frame-point.captured<=2?point.value:null;
    }

    @SubscribeEvent
    static void before(RenderLivingEvent.Pre<?,?> event) {
        if(GlbLights.collecting() && RenderSystem.getProjectionMatrix().m33()==0)
            GlbLights.before(event.getEntity().getId(),event.getPoseStack().last().pose(),event.getPartialTick());
        var c=requests.get(event.getEntity());
        if(c==null) return;
        c.frame=-1;
        // GUI previews use an orthographic projection and don't have world coordinates.
        if(RenderSystem.getProjectionMatrix().m33()!=0) return;
        c.inverse.set(event.getPoseStack().last().pose()).invert();
        c.feet=event.getEntity().getPosition(event.getPartialTick());
        c.frame=current;
    }

    static boolean needs(net.minecraft.world.entity.LivingEntity entity,String id) { var c=requests.get(entity); return c!=null && c.frame==current; }

    static void capture(LivingEntity entity,String id,Matrix4f model,GlbModel mesh) {
        var c=requests.get(entity);
        if(c==null || c.frame!=current) return;
        for(var entry:c.points.entrySet()) {
            var key=entry.getKey();
            if(!id.equals(key.id)) continue;
            var point=entry.getValue();
            var node=mesh.nodeMatrix(key.node);
            point.value=node==null?null:world(c.feet,c.inverse,model,node);
            point.captured=current;
        }
    }

    static Socket world(Vec3 feet,Matrix4f inverse,Matrix4f model,Matrix4f node) {
        var transform=new Matrix4f(inverse).mul(model).mul(node);
        var p=transform.getTranslation(new Vector3f());
        var forward=transform.transformDirection(new Vector3f(0,0,-1)).normalize();
        var up=transform.transformDirection(new Vector3f(0,1,0)).normalize();
        if(!p.isFinite() || !forward.isFinite() || !up.isFinite()) return null;
        return new Socket(feet.add(p.x,p.y,p.z),new Vec3(forward),new Vec3(up));
    }
}
