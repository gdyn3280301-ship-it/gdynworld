package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.mixin.client.RenderTargetAccess;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ViewArea;
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import org.joml.Matrix4f;
import static org.lwjgl.opengl.GL32C.*;

public final class WorldPass {
    private static boolean failed,inside,filterLayers,raw;
    private static int original;
    private static RenderTarget main;
    private static float shiftX,shiftY;
    private static Matrix4f savedProjection;
    private static VertexSorting savedSorting;

    static float jitterX() { return shiftX; }
    static float jitterY() { return shiftY; }

    static Matrix4f shifted(Matrix4f projection,float x,float y,int w,int h) {
        // Translate clip coordinates by a multiple of w, including for off-axis projections.
        return new Matrix4f().translation(2*x/w,2*y/h,0).mul(projection);
    }

    public static Matrix4f projection(RenderHooks.Frame frame,Matrix4f originalMatrix) {
        if (frame==null || !RenderHooks.PROJECTION_OFFSET.active()) return originalMatrix;
        var mc=Minecraft.getInstance();
        var dest=mc.getMainRenderTarget();
        if (mc.level==null || mc.options.graphicsMode().get()==GraphicsStatus.FABULOUS ||
                !SceneSnapshot.compatible(dest.frameBufferId,dest.width,dest.height)) return originalMatrix;
        var offset=RenderHooks.PROJECTION_OFFSET.apply(frame,RenderHooks.PixelShift.ZERO);
        if (offset.x()==0 && offset.y()==0) return originalMatrix;
        if (offset.requireOutput()!=null && !RenderFrame.targets.available(offset.requireOutput(),
                mc.level,dest.width,dest.height,hdr())) return originalMatrix;
        shiftX=offset.x();
        shiftY=offset.y();
        savedProjection=new Matrix4f(RenderSystem.getProjectionMatrix());
        savedSorting=RenderSystem.getVertexSorting();
        var adjusted=shifted(originalMatrix,shiftX,shiftY,dest.width,dest.height);
        RenderSystem.setProjectionMatrix(adjusted,savedSorting);
        return adjusted;
    }

    public static boolean begin() {
        if(inside) return false;
        inside=true;
        shiftX=shiftY=0;
        filterLayers=com.gaodynasty.gdynworld.api.render.RenderHooks.LIVING_LAYER.active() && RenderMode.custom();
        ShaderFx.beginWorld();
        RenderProfile.next();
        raw=RenderHooks.FLOAT_SCENE.active();
        if(failed || !(raw || GdynClientConfig.worldHdr()) || !RenderMode.custom()) {
            if(main!=null) release();
            return true;
        }
        var mc=Minecraft.getInstance();
        var dest=mc.getMainRenderTarget();
        if(!(dest instanceof RenderTargetAccess) || mc.options.graphicsMode().get()==GraphicsStatus.FABULOUS ||
                (long)dest.width*dest.height>9_000_000 ||
                !SceneSnapshot.compatible(dest.frameBufferId,dest.width,dest.height) ||
                glGetFramebufferAttachmentParameteri(GL_DRAW_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,
                        GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME)!=dest.getColorTextureId()) {
            if(main!=null) release();
            return true;
        }
        try {
            int texture=WorldExposure.prepare(dest.width,dest.height);
            main=dest;
            original=dest.getColorTextureId();
            swap(texture);
            PassState.check();
        } catch(RuntimeException error) {
            if(original!=0) swap(original);
            original=0;
            release();
            failed=true;
            com.mojang.logging.LogUtils.getLogger().warn("World HDR unavailable",error);
        }
        return true;
    }

    private static void swap(int id) {
        PassState.attach(GL_COLOR_ATTACHMENT0,id);
        ((RenderTargetAccess)main).gdynworld$color(id);
    }

    public static void end(boolean completed) {
        try {
            // Run while the HDR attachment is still active. Always undo the swap on failure.
            if (original==0) {
                if (completed) ShaderFx.beforeTone();
                return;
            }
            int bound=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
            try {
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER,main.frameBufferId);
                try {
                    if (completed) ShaderFx.beforeTone();
                } finally {
                    glBindFramebuffer(GL_DRAW_FRAMEBUFFER,main.frameBufferId);
                    swap(original);
                }
                if(completed) {
                    RenderProfile.begin(RenderTimers.Stage.HDR);
                    try { if(raw) WorldExposure.copy(main.frameBufferId); else WorldExposure.resolve(main.frameBufferId,GdynClientConfig.autoExposure(),System.nanoTime()); }
                    finally { RenderProfile.end(RenderTimers.Stage.HDR); }
                }
            } finally {
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER,bound);
            }
        } catch (RuntimeException | Error error) {
            completed=false;
            throw error;
        } finally {
            if (!completed) ShaderFx.beginWorld();
            original=0;
            filterLayers=false;
            inside=false;
            if (savedProjection!=null) {
                RenderSystem.setProjectionMatrix(savedProjection,savedSorting);
                savedProjection=null;
                savedSorting=null;
            }
        }
    }

    public static boolean filterLayers() { return filterLayers; }

    static boolean hdr() { return original!=0; }

    static void release() {
        if(original!=0) return;
        main=null;
        WorldExposure.release();
    }

    public interface TerrainSource { ViewArea gdynworld$area(); }
}
