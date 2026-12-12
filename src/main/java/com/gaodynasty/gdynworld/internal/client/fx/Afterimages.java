package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.npc.NpcRenderer;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * 残影：把一个实体用它现在的动作、指定的位置和朝向，半透明地再画一遍（皮肤一层，NPC 的装备和模型效果不画）。
 * 走原版实体渲染器，所以任何实体都行；非 NPC 的所有层都换成它主贴图的半透明。
 */
public final class Afterimages {
    private Afterimages() {}

    public static void draw(PoseStack pose, MultiBufferSource.BufferSource buffers, Vec3 cam, Entity e, Vec3 at, float yaw, int argb,
                            float partial) {
        Minecraft mc = Minecraft.getInstance();
        var dispatcher = mc.getEntityRenderDispatcher();
        var renderer = dispatcher.getRenderer(e);
        net.minecraft.resources.ResourceLocation tex = renderer.getTextureLocation(e);
        float a = ((argb >>> 24) & 0xFF) / 255F, r = ((argb >> 16) & 0xFF) / 255F, g = ((argb >> 8) & 0xFF) / 255F, b = (argb & 0xFF) / 255F;
        MultiBufferSource ghost = type -> new Tinted(buffers.getBuffer(e instanceof GdynNpc ? type : RenderType.entityTranslucent(tex)), r, g, b, a);
        float body = 0, bodyO = 0, head = 0, headO = 0;
        LivingEntity living = e instanceof LivingEntity l ? l : null;
        if (living != null) {
            body = living.yBodyRot;
            bodyO = living.yBodyRotO;
            head = living.yHeadRot;
            headO = living.yHeadRotO;
            float turn = yaw - net.minecraft.util.Mth.rotLerp(partial, bodyO, body);
            living.yBodyRot = living.yBodyRotO = yaw;
            living.yHeadRot = living.yHeadRotO = net.minecraft.util.Mth.rotLerp(partial, headO, head) + turn;
        }
        NpcRenderer.ghostPass = true;
        try {
            Vec3 rel = at.subtract(cam);
            dispatcher.render(e, rel.x, rel.y, rel.z, yaw, partial, pose, ghost, LightTexture.FULL_BRIGHT);
        } finally {
            NpcRenderer.ghostPass = false;
            if (living != null) {
                living.yBodyRot = body;
                living.yBodyRotO = bodyO;
                living.yHeadRot = head;
                living.yHeadRotO = headO;
            }
        }
    }

    /** 顶点颜色乘上残影的颜色和透明度。 */
    private record Tinted(VertexConsumer inner, float r, float g, float b, float a) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            inner.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            inner.setColor((int) (red * r), (int) (green * g), (int) (blue * b), (int) (alpha * a));
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            inner.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            inner.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            inner.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            inner.setNormal(x, y, z);
            return this;
        }
    }
}
