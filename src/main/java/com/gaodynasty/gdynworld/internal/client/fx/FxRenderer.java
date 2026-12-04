package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.fx.FxDef;
import com.gaodynasty.gdynworld.internal.fx.FxLibrary;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * 画效果库里的效果：地上的（跟着实体或者在一个点，画在地面上）和屏幕上的（准星）。每层按自己的时间线变大小、透明度、转动。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class FxRenderer {
    private record Playing(FxDef def, int entity, Vec3 pos, int color, long start) {}

    private static final List<Playing> PLAYING = new ArrayList<>();
    private static final float LIFT = 0.06F;

    private FxRenderer() {}

    public static void play(FxDef def, int entity, Vec3 pos, int color) {
        PLAYING.add(new Playing(def, entity, pos, color, Util.getMillis()));
    }

    /** 播放一个库里的效果（客户端自己用，比如点地标记）。 */
    public static void playLocal(String id, Vec3 pos, int color) {
        FxDef def = FxLibrary.get(id);
        if (def != null) {
            play(def, -1, pos, color);
        }
    }

    private static int argb(int layerColor, int playColor, float alpha) {
        int c = layerColor != 0 ? layerColor : playColor != 0 ? playColor : 0xFFB07CFF;
        int a = (int) (Mth.clamp(alpha, 0, 1) * ((c >>> 24) == 0 ? 255 : (c >>> 24)));
        return (a << 24) | (c & 0xFFFFFF);
    }

    @SubscribeEvent
    static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || PLAYING.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = Util.getMillis();
        PLAYING.removeIf(p -> !p.def.loop() && now - p.start > p.def.length() + 50);
        if (PLAYING.isEmpty() || mc.level == null) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(RenderType.debugQuads());
        Matrix4f m = poseStack.last().pose();
        for (Playing p : PLAYING) {
            Vec3 at = p.pos;
            if (p.entity >= 0) {
                Entity e = mc.level.getEntity(p.entity);
                if (e != null) {
                    at = e.getPosition(partial);
                }
            }
            float cx = (float) (at.x - cam.x), cy = (float) (at.y - cam.y) + LIFT, cz = (float) (at.z - cam.z);
            long ms = now - p.start;
            for (FxDef.Layer l : p.def.layers()) {
                float t = l.progress(ms, p.def.loop());
                if (t < 0 || t > 1) {
                    continue;
                }
                float size = Mth.lerp(t, l.sizeFrom(), l.sizeTo());
                int color = argb(l.color(), p.color, Mth.lerp(t, l.alphaFrom(), l.alphaTo()));
                float rot = (float) Math.toRadians(l.spin() * ms / 1000.0);
                float cos = Mth.cos(rot), sin = Mth.sin(rot);
                float[] pts = l.points();
                for (int i = 0; i + 3 < pts.length; i += 4) {
                    float x0 = (pts[i] * cos - pts[i + 1] * sin) * size, z0 = (pts[i] * sin + pts[i + 1] * cos) * size;
                    float x1 = (pts[i + 2] * cos - pts[i + 3] * sin) * size, z1 = (pts[i + 2] * sin + pts[i + 3] * cos) * size;
                    segment(vc, m, cx + x0, cy, cz + z0, cx + x1, cy, cz + z1, l.thickness(), color);
                }
            }
        }
        buffers.endBatch(RenderType.debugQuads());
    }

    /** 地面上一段有粗细的线（平铺在 y 上）。 */
    private static void segment(VertexConsumer vc, Matrix4f m, float x0, float y, float z0, float x1, float y1, float z1,
                                float thick, int color) {
        float dx = x1 - x0, dz = z1 - z0;
        float len = Mth.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4F) {
            dx = 1;
            dz = 0;
            len = 1;
            x1 = x0 + thick;
            z1 = z0;
        }
        float nx = -dz / len * thick / 2, nz = dx / len * thick / 2;
        int a = color >>> 24, r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        vc.addVertex(m, x0 + nx, y, z0 + nz).setColor(r, g, b, a);
        vc.addVertex(m, x1 + nx, y, z1 + nz).setColor(r, g, b, a);
        vc.addVertex(m, x1 - nx, y, z1 - nz).setColor(r, g, b, a);
        vc.addVertex(m, x0 - nx, y, z0 - nz).setColor(r, g, b, a);
    }

    // ---- 屏幕上（准星） ----

    /** 在屏幕 (x, y) 画一个效果（像素为单位），{@code ms} 是从开始瞄准到现在的毫秒。 */
    public static void drawScreen(GuiGraphics g, FxDef def, int x, int y, int color, long ms) {
        for (FxDef.Layer l : def.layers()) {
            float t = l.progress(ms, def.loop());
            if (t < 0 || t > 1) {
                continue;
            }
            float size = Mth.lerp(t, l.sizeFrom(), l.sizeTo());
            int c = argb(l.color(), color, Mth.lerp(t, l.alphaFrom(), l.alphaTo()));
            int thick = Math.max(1, Math.round(l.thickness()));
            float rot = (float) Math.toRadians(l.spin() * ms / 1000.0);
            float cos = Mth.cos(rot), sin = Mth.sin(rot);
            float[] pts = l.points();
            for (int i = 0; i + 3 < pts.length; i += 4) {
                float x0 = (pts[i] * cos - pts[i + 1] * sin) * size, y0 = (pts[i] * sin + pts[i + 1] * cos) * size;
                float x1 = (pts[i + 2] * cos - pts[i + 3] * sin) * size, y1 = (pts[i + 2] * sin + pts[i + 3] * cos) * size;
                int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0))));
                for (int s = 0; s <= steps; s++) {
                    int px = x + Math.round(Mth.lerp(s / (float) steps, x0, x1));
                    int py = y + Math.round(Mth.lerp(s / (float) steps, y0, y1));
                    g.fill(px, py, px + thick, py + thick, c);
                }
            }
        }
    }
}
