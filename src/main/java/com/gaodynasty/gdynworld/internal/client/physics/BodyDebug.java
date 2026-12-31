package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.physics.backend.DebugLines;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@EventBusSubscriber(value=Dist.CLIENT,modid="gdynworld")
public final class BodyDebug {
    private static final Map<Integer,Overlay> ACTIVE = new HashMap<>();
    private static final class Overlay {
        long expires;
        DebugLines data;
        ClientBodies.Entry source;
        int version;
        List<Colliders.Box> boxes;
    }

    static void clear() { ACTIVE.clear(); }

    public static void receive(DebugLines data) {
        var level=Minecraft.getInstance().level;
        if (level==null || !level.dimension().location().equals(data.dimension())) return;
        if (ACTIVE.size()>=32 && !ACTIVE.containsKey(data.id())) return;
        var overlay=ACTIVE.computeIfAbsent(data.id(),ignored -> new Overlay());
        overlay.data=data;
        overlay.expires=level.getGameTime()+8;
    }

    @SubscribeEvent
    static void draw(RenderLevelStageEvent event) {
        if (ACTIVE.isEmpty() || event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc=Minecraft.getInstance();
        var stack=event.getPoseStack();
        if (mc.level==null || stack==null) return;
        ACTIVE.values().removeIf(o -> o.expires<mc.level.getGameTime());
        if (ACTIVE.isEmpty()) return;
        var buffers=mc.renderBuffers().bufferSource();
        var lines=buffers.getBuffer(RenderType.lines());
        var camera=event.getCamera().getPosition();
        float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        int budget=512;
        var rotation = new Quaternionf();
        for (var view : ACTIVE.values()) {
            var entry=ClientBodies.BODIES.get(view.data.id());
            if (entry==null) continue;
            var pose=entry.shown(partial);
            var at=pose.position();
            stack.pushPose();
            try {
                stack.translate(at.x-camera.x,at.y-camera.y,at.z-camera.z);
                stack.mulPose(rotation.set(pose.rotation()));
                for (var line : view.data.lines()) {
                    var n=line.b().subtract(line.a()).normalize();
                    int color=line.rgb();
                    for (int i=0;i<2;i++) {
                        var v=i==0 ? line.a() : line.b();
                        lines.addVertex(stack.last(),(float)v.x,(float)v.y,(float)v.z)
                                .setColor(color>>16&255,color>>8&255,color&255,255)
                                .setNormal(stack.last(),(float)n.x,(float)n.y,(float)n.z);
                    }
                }
                if (budget<=0) continue;
                if (view.source!=entry || view.version!=entry.version) {
                    view.source=entry;
                    view.version=entry.version;
                    view.boxes=entry.boxes();
                }
                for (var box : view.boxes) {
                    if (budget--<=0) break;
                    stack.pushPose();
                    try {
                        var p=box.local().position();
                        stack.translate(p.x,p.y,p.z);
                        stack.mulPose(rotation.set(box.local().rotation()));
                        var size=box.size();
                        double x=size.x*.5, y=size.y*.5, z=size.z*.5;
                        LevelRenderer.renderLineBox(stack,lines,-x,-y,-z,x,y,z,.1f,.85f,1,1);
                    } finally { stack.popPose(); }
                }
            } finally { stack.popPose(); }
        }
        buffers.endBatch(RenderType.lines());
    }
}
