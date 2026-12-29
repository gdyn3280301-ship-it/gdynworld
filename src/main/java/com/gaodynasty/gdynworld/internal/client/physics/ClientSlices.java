package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.client.fx.Clip;
import com.gaodynasty.gdynworld.internal.client.portal.ClientDoors;
import com.gaodynasty.gdynworld.internal.portal.DoorNet;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Quaternionf;

import java.util.List;
import java.util.Map;
import java.util.HashMap;

/** Remote geometry is render-only. Never register it as a local block, placement target or body. */
@EventBusSubscriber(value=Dist.CLIENT,modid="gdynworld")
public final class ClientSlices {
    private static final Map<Integer,Slice> ACTIVE=new HashMap<>();
    private static final class Slice {
        int door;
        boolean remote;
        long expiry;
        Colliders.Pose last, now;
        List<DoorNet.Part> parts=List.of();
    }

    @SubscribeEvent
    static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel) ACTIVE.clear();
    }

    static int localDoor(int id) {
        if (ACTIVE.isEmpty()) return 0;
        var view=ACTIVE.get(id);
        return view==null || view.remote ? 0 : view.door;
    }

    public static void receive(DoorNet.Slice data) {
        var level=Minecraft.getInstance().level;
        if (level==null || !level.dimension().location().equals(data.dimension())) return;
        if (data.door()==0) { ACTIVE.remove(data.id()); return; }
        if (ACTIVE.size()>=64 && !ACTIVE.containsKey(data.id())) return;
        var view=ACTIVE.computeIfAbsent(data.id(),ignored->new Slice());
        view.expiry=level.getGameTime()+8;
        view.remote=data.remote();
        view.last=view.now==null || view.door!=data.door() ? data.pose() : view.now;
        view.now=data.pose();
        view.door=data.door();
        if (!data.parts().isEmpty()) view.parts=data.parts();
    }

    private static void transform(PoseStack stack,Colliders.Pose pose) {
        var p=pose.position();
        stack.translate(p.x,p.y,p.z);
        stack.mulPose(new Quaternionf(pose.rotation()));
    }

    @SubscribeEvent
    static void draw(RenderLevelStageEvent event) {
        if (ACTIVE.isEmpty() || event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc=Minecraft.getInstance();
        var stack=event.getPoseStack();
        if (mc.level==null || stack==null) return;
        ACTIVE.values().removeIf(v->v.expiry<mc.level.getGameTime());
        var camera=event.getCamera().getPosition();
        var buffers=mc.renderBuffers().bufferSource();
        float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        int budget=2048;
        for (var view:ACTIVE.values()) {
            if (!view.remote || view.parts.isEmpty()) continue;
            var door=ClientDoors.get(view.door);
            if (door==null || door.front(camera)<0) continue;
            var pose=view.last.interpolate(view.now,partial);
            int light=LevelRenderer.getLightColor(mc.level,BlockPos.containing(door.at()));
            buffers.endBatch();
            new ClientHalves.View(pose,door).clip(camera,RenderSystem.getModelViewMatrix(),RenderSystem.getProjectionMatrix());
            stack.pushPose();
            try {
                stack.translate(-camera.x,-camera.y,-camera.z);
                transform(stack,pose);
                for (var part:view.parts) {
                    stack.pushPose();
                    try {
                        transform(stack,part.local());
                        var local=pose.then(part.local());
                        for (var cell:part.cells()) {
                            var pos=cell.pos();
                            if (door.front(local.world(pos.getCenter()))<-.87) continue;
                            if (budget--<=0) return;
                            stack.pushPose();
                            try {
                                stack.translate(pos.getX(),pos.getY(),pos.getZ());
                                mc.getBlockRenderer().renderSingleBlock(cell.state(),stack,buffers,light,OverlayTexture.NO_OVERLAY);
                            } finally { stack.popPose(); }
                        }
                    } finally { stack.popPose(); }
                }
            } finally {
                stack.popPose();
                try { buffers.endBatch(); } finally { Clip.off(); }
            }
        }
    }
}
