package com.gaodynasty.gdynworld.internal.physics.movement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;

/** Share vanilla F3+B. No render work outside the hitbox overlay. */
@EventBusSubscriber(value=Dist.CLIENT,modid="gdynworld")
public final class PlatformDebug {
    private static void edge(com.mojang.blaze3d.vertex.VertexConsumer lines,
                             com.mojang.blaze3d.vertex.PoseStack.Pose pose,
                             net.minecraft.world.phys.Vec3 a, net.minecraft.world.phys.Vec3 b) {
        var d=b.subtract(a).normalize();
        lines.addVertex(pose,(float)a.x,(float)a.y,(float)a.z).setColor(50,212,255,255)
                .setNormal(pose,(float)d.x,(float)d.y,(float)d.z);
        lines.addVertex(pose,(float)b.x,(float)b.y,(float)b.z).setColor(50,212,255,255)
                .setNormal(pose,(float)d.x,(float)d.y,(float)d.z);
    }

    @SubscribeEvent
    static void draw(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc=Minecraft.getInstance();
        if(mc.level==null || !mc.getEntityRenderDispatcher().shouldRenderHitBoxes()) return;
        var world=Platforms.WORLDS.get(mc.level);
        var stack=event.getPoseStack();
        if(world==null || stack==null) return;
        var camera=event.getCamera().getPosition();
        var buffers=mc.renderBuffers().bufferSource();
        var lines=buffers.getBuffer(RenderType.lines());
        for(var p:world.near(new AABB(camera,camera).inflate(128))) {
            var pose=Platforms.sample(mc.level,p.id,event.getPartialTick().getGameTimeDeltaPartialTick(false));
            stack.pushPose();
            try {
                var v=pose.position().subtract(camera);
                stack.translate(v.x,v.y,v.z);
                stack.mulPose(new Quaternionf(pose.rotation()));
                for(var mesh:p.shape.meshes()) {
                    var vertices=mesh.points();
                    for(var face:mesh.faces()) {
                        var a=vertices.get(face.a());
                        var b=vertices.get(face.b());
                        var c=vertices.get(face.c());
                        edge(lines,stack.last(),a,b);
                        edge(lines,stack.last(),b,c);
                        edge(lines,stack.last(),c,a);
                    }
                }
                for(var part:p.shape.boxes()) {
                    stack.pushPose();
                    try {
                        var offset=part.local().position();
                        stack.translate(offset.x,offset.y,offset.z);
                        stack.mulPose(new Quaternionf(part.local().rotation()));
                        var h=part.size().scale(.5);
                        LevelRenderer.renderLineBox(stack,lines,new AABB(-h.x,-h.y,-h.z,h.x,h.y,h.z),.15f,1,.7f,1);
                    } finally { stack.popPose(); }
                }
            } finally { stack.popPose(); }
        }
        buffers.endBatch(RenderType.lines());
    }
}
