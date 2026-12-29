package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.RenderHooks.StageFrame;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.PoseStack;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;
import java.util.function.Consumer;
import static org.lwjgl.opengl.GL32C.*;

/** Guard a script stage without resetting the stage's initial depth, blend or target. */
public final class ScriptDrawState {
    private ScriptDrawState() {}

    public static void draw(StageFrame frame, Consumer<StageFrame> listener) {
        var e=frame.event();
        PoseStack stack=new PoseStack();
        stack.mulPose(e.getPoseStack().last().pose());
        stack.last().normal().set(e.getPoseStack().last().normal());
        // A callback can leave an arbitrary number of pushes (or pop too many).
        var event=new RenderLevelStageEvent(e.getStage(),e.getLevelRenderer(),stack,
                new Matrix4f(e.getModelViewMatrix()),new Matrix4f(e.getProjectionMatrix()),
                e.getRenderTick(),e.getPartialTick(),e.getCamera(),e.getFrustum());
        var isolated=new StageFrame(event,frame.view(),frame.externalShaders(),frame.camera(),
                frame.clipOrigin(),frame.clipNormal());

        var shader=RenderSystem.getShader();
        int program=glGetInteger(GL_CURRENT_PROGRAM);
        var color=RenderSystem.getShaderColor().clone();
        var fog=RenderSystem.getShaderFogColor().clone();
        var shape=RenderSystem.getShaderFogShape();
        float start=RenderSystem.getShaderFogStart(),end=RenderSystem.getShaderFogEnd();
        float line=RenderSystem.getShaderLineWidth(),glint=RenderSystem.getShaderGlintAlpha();
        var sorting=RenderSystem.getVertexSorting();
        var projection=new Matrix4f(RenderSystem.getProjectionMatrix());
        var model=new Matrix4f(RenderSystem.getModelViewStack());
        var texture=new Matrix4f(RenderSystem.getTextureMatrix());
        int[] textures=new int[12];
        for (int i=0;i<textures.length;i++) textures[i]=RenderSystem.getShaderTexture(i);
        int read=glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        boolean scissors=glIsEnabled(GL_SCISSOR_TEST);
        try (var memory=MemoryStack.stackPush(); var state=new PassState(textures.length,false)) {
            var box=memory.mallocInt(4);
            var mask=memory.malloc(4);
            glGetIntegerv(GL_SCISSOR_BOX,box);
            glGetBooleanv(GL_COLOR_WRITEMASK,mask);
            try {
                listener.accept(isolated);
            } finally {
                BufferUploader.invalidate();
                // Reset ShaderInstance's last-program cache before PassState restores GL.
                var current=RenderSystem.getShader();
                if (current!=shader || glGetInteger(GL_CURRENT_PROGRAM)!=program) {
                    if (current!=null) current.clear();
                    else if (shader!=null) shader.clear();
                }
                RenderSystem.setShader(() -> shader);
                RenderSystem.setShaderColor(color[0],color[1],color[2],color[3]);
                RenderSystem.setShaderFogColor(fog[0],fog[1],fog[2],fog[3]);
                RenderSystem.setShaderFogStart(start);
                RenderSystem.setShaderFogEnd(end);
                RenderSystem.setShaderFogShape(shape);
                RenderSystem.setShaderGlintAlpha(glint);
                RenderSystem.lineWidth(line);
                RenderSystem.setProjectionMatrix(projection,sorting);
                RenderSystem.getModelViewStack().set(model);
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setTextureMatrix(texture);
                for (int i=0;i<textures.length;i++) RenderSystem.setShaderTexture(i,textures[i]);
                state.restoreRenderSystem();
                glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
                boolean r=mask.get(0)!=0,g=mask.get(1)!=0,b=mask.get(2)!=0,a=mask.get(3)!=0;
                RenderSystem.colorMask(r,g,b,a);
                glColorMask(r,g,b,a);
                RenderSystem.enableScissor(box.get(0),box.get(1),box.get(2),box.get(3));
                if (scissors) glEnable(GL_SCISSOR_TEST);
                else { RenderSystem.disableScissor(); glDisable(GL_SCISSOR_TEST); }
            }
        }
    }
}
