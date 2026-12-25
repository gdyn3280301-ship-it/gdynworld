package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.asset.SecondaryBuffers;
import com.gaodynasty.gdynworld.internal.client.physics.BodyScene;
import com.gaodynasty.gdynworld.internal.client.physics.ClientPieces;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;

import static org.lwjgl.opengl.GL32C.*;

/** 物理物体画进阴影和额外视图。刚体、软体、碎块每帧只收一次，几个视图共用；船身方块直接画它常驻显卡的网格。 */
final class ViewBodies {
    private static final double REACH = 128;

    private static final class Mesh implements SecondaryBuffers {
        final ViewMesh mesh = new ViewMesh();
        RenderType last;
        ResourceLocation texture;

        /** 前一种类型攒的先收成一组。 */
        void settle() {
            if (last != null && texture != null) mesh.commit(Minecraft.getInstance().getTextureManager().getTexture(texture).getId());
            else mesh.rollback();
            last = null;
        }

        @Override public VertexConsumer getBuffer(RenderType type) {
            if (type != last) {
                settle();
                last = type;
                texture = type instanceof RenderType.CompositeRenderType c ? c.state().textureState.cutoutTexture().orElse(null) : null;
            }
            return mesh;
        }

        @Override public double distanceSquared() { return 0; }
        @Override public boolean fits(int vertices, int materials) { settle(); return mesh.fits(vertices, materials); }
        @Override public VertexConsumer vertices() { return mesh; }
        @Override public boolean shadow() { return true; }
        @Override public void commit(ResourceLocation texture, boolean transparent, ResourceLocation mask, int glow) {
            mesh.commit(Minecraft.getInstance().getTextureManager().getTexture(texture).getId());
        }
    }

    private static Mesh shared;
    private static int frame = -1;
    private static Vec3 eye = Vec3.ZERO;
    private static boolean failed;

    private ViewBodies() {}

    static boolean any() {
        return !failed && (BodyScene.any() || ClientPieces.any());
    }

    /** 程序已经在用、{@code transform} 已经设成 {@code view}。 */
    static void draw(int program, Matrix4f view, Vec3 origin) {
        if (failed) return;
        try {
            if (BodyScene.any()) {
                if (shared == null) shared = new Mesh();
                if (frame != ShaderFx.frameId()) {
                    frame = ShaderFx.frameId();
                    eye = RenderFrame.camera();
                    shared.mesh.reset();
                    BodyScene.collect(shared, eye, RenderFrame.partial, REACH);
                    shared.settle();
                }
                glUniform3f(glGetUniformLocation(program, "offset"), (float) (eye.x - origin.x), (float) (eye.y - origin.y), (float) (eye.z - origin.z));
                shared.mesh.draw(program);
                glUniform3f(glGetUniformLocation(program, "offset"), 0, 0, 0);
            }
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getId());
            int at = glGetUniformLocation(program, "transform");
            float[] m = new float[16];
            var all = new Matrix4f();
            ClientPieces.shadow(origin, REACH, (pose, box) -> {
                view.mul(pose, all);
                if (!new FrustumIntersection(all).testAab((float) box.minX, (float) box.minY, (float) box.minZ, (float) box.maxX, (float) box.maxY, (float) box.maxZ)) return false;
                glUniformMatrix4fv(at, false, all.get(m));
                return true;
            });
        } catch (RuntimeException e) {
            failed = true;
            com.mojang.logging.LogUtils.getLogger().warn("Bodies are left out of shadows and extra views", e);
        }
    }

    static void close() {
        if (shared != null) shared.mesh.close();
        shared = null;
        frame = -1;
        failed = false;
    }
}
