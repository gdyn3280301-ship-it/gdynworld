package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.ResidentDisplay;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * 把住在建筑里的 NPC 画在建筑脚本给的位置上（坐、站、躺），用的就是 NPC 模型和它的装备。只是画出来的，不是实体。
 * 每个位置一个不加进世界的 NPC 对象，只用来给渲染器读外观。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ResidentRenderer {
    private static final Map<String, GdynNpc> PUPPETS = new HashMap<>();
    private static final Map<String, Integer> LOOKS = new HashMap<>();

    private ResidentRenderer() {}

    @SubscribeEvent
    static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            PUPPETS.clear();
            return;
        }
        var shown = ResidentDisplay.client();
        if (shown.isEmpty()) {
            PUPPETS.clear();
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        var dispatcher = mc.getEntityRenderDispatcher();
        java.util.Set<String> used = new java.util.HashSet<>();
        shown.forEach((building, list) -> {
            for (int i = 0; i < list.size(); i++) {
                ResidentDisplay.Shown s = list.get(i);
                if (mc.player.distanceToSqr(s.x(), s.y(), s.z()) > ResidentDisplay.RANGE * ResidentDisplay.RANGE) {
                    continue;
                }
                String key = building + "#" + i;
                used.add(key);
                GdynNpc npc = PUPPETS.computeIfAbsent(key, k -> GdynEntities.NPC.get().create(mc.level));
                if (npc == null) {
                    continue;
                }
                int look = s.look().hashCode();
                if (!Integer.valueOf(look).equals(LOOKS.get(key))) {
                    LOOKS.put(key, look);
                    try {
                        npc.readAdditionalSaveData(s.look());
                    } catch (RuntimeException ignored) {
                        // 外观读不了就用默认的
                    }
                }
                npc.setPos(s.x(), s.y(), s.z());
                npc.setYRot(s.yaw());
                npc.yRotO = s.yaw();
                npc.yBodyRot = s.yaw();
                npc.yBodyRotO = s.yaw();
                npc.yHeadRot = s.yaw();
                npc.yHeadRotO = s.yaw();
                npc.displayPose = s.pose();
                int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(s.x(), s.y() + 0.5, s.z()));
                pose.pushPose();
                pose.translate(s.x() - cam.x, s.y() - cam.y, s.z() - cam.z);
                if (s.pose() == 2) {
                    // 躺着：整个人放倒，头朝朝向的方向。
                    pose.mulPose(Axis.YP.rotationDegrees(-s.yaw()));
                    pose.translate(0, 0.25, 0);
                    pose.mulPose(Axis.XP.rotationDegrees(90));
                    pose.mulPose(Axis.YP.rotationDegrees(s.yaw()));
                    pose.translate(0, -0.9, 0);
                }
                dispatcher.render(npc, 0, 0, 0, s.yaw(), event.getPartialTick().getGameTimeDeltaPartialTick(false), pose, buffers, light);
                pose.popPose();
            }
        });
        buffers.endBatch();
        PUPPETS.keySet().retainAll(used);
        LOOKS.keySet().retainAll(used);
    }
}
