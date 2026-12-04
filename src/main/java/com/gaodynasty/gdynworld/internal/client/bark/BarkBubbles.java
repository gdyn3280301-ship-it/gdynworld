package com.gaodynasty.gdynworld.internal.client.bark;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 在NPC头以上的语音泡(类似于名称标记，总是面对镜头),几秒后逐渐消失。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class BarkBubbles {
    private static final long SHOW_MILLIS = 4500;
    private static final long FADE_MILLIS = 600;
    private static final int WRAP = 120;

    private record Bubble(net.minecraft.network.chat.Component text, long start) {}

    private static final Map<Integer, Bubble> BUBBLES = new HashMap<>();

    private BarkBubbles() {}

    public static void show(GdynNpc npc, net.minecraft.network.chat.Component text) {
        if (GdynClientConfig.barkBubbles()) {
            BUBBLES.put(npc.getId(), new Bubble(text, Util.getMillis()));
        }
        if (GdynClientConfig.barkChat() && Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(
                    net.minecraft.network.chat.Component.empty().append(npc.getDisplayName()).append(": ").append(text), false);
        }
    }

    /** 服务端让 NPC 说的话，在客户端线程里显示。 */
    @SubscribeEvent
    static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        com.gaodynasty.gdynworld.internal.network.SayPayload p;
        while ((p = com.gaodynasty.gdynworld.internal.network.SayPayload.RECEIVED.poll()) != null) {
            if (mc.level != null && mc.level.getEntity(p.npcId()) instanceof GdynNpc npc) {
                show(npc, p.text());
            }
        }
    }

    @SubscribeEvent
    static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || BUBBLES.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        PoseStack pose = event.getPoseStack();
        if (mc.level == null || pose == null) {
            return;
        }
        long now = Util.getMillis();
        BUBBLES.entrySet().removeIf(e -> now - e.getValue().start() > SHOW_MILLIS || !(mc.level.getEntity(e.getKey()) instanceof GdynNpc));
        Font font = mc.font;
        Vec3 cam = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        for (var e : BUBBLES.entrySet()) {
            GdynNpc npc = (GdynNpc) mc.level.getEntity(e.getKey());
            Bubble b = e.getValue();
            long age = now - b.start();
            float alpha = age > SHOW_MILLIS - FADE_MILLIS ? (SHOW_MILLIS - age) / (float) FADE_MILLIS : 1.0F;
            double x = Mth.lerp(partial, npc.xo, npc.getX()) - cam.x;
            double y = Mth.lerp(partial, npc.yo, npc.getY()) + npc.getBbHeight() + 0.75 - cam.y;
            double z = Mth.lerp(partial, npc.zo, npc.getZ()) - cam.z;
            List<FormattedCharSequence> lines = font.split(b.text(), WRAP);
            pose.pushPose();
            pose.translate(x, y, z);
            pose.mulPose(event.getCamera().rotation());
            float scale = 0.025F * (float) Math.max(1.0, cam.distanceTo(npc.position()) / 16.0);
            pose.scale(scale, -scale, scale);
            Matrix4f m = pose.last().pose();
            int text = ((int) (alpha * 255) << 24) | 0xFFFFFF;
            int bg = ((int) (alpha * 160) << 24) | 0x201A26;
            for (int i = 0; i < lines.size(); i++) {
                FormattedCharSequence line = lines.get(i);
                float lx = -font.width(line) / 2.0F;
                float ly = (i - lines.size()) * (font.lineHeight + 1);
                font.drawInBatch(line, lx, ly, text, false, m, buffers, Font.DisplayMode.SEE_THROUGH, bg, LightTexture.FULL_BRIGHT);
            }
            pose.popPose();
        }
        buffers.endBatch();
    }
}
