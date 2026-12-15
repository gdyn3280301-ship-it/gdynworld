package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.mixin.client.RenderTargetAccess;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ViewArea;
import static org.lwjgl.opengl.GL32C.*;

public final class WorldPass {
    private static boolean failed,inside,filterLayers;
    private static int original;
    private static RenderTarget main;

    public static boolean begin() {
        if(inside) return false;
        inside=true;
        filterLayers=com.gaodynasty.gdynworld.api.render.RenderHooks.LIVING_LAYER.active() && RenderMode.custom();
        RenderProfile.next();
        if(failed || !GdynClientConfig.worldHdr() || !RenderMode.custom()) {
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
            if(original==0) return;
            int bound=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
            try {
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER,main.frameBufferId);
                swap(original);
                if(completed) {
                    RenderProfile.begin(RenderTimers.Stage.HDR);
                    try { WorldExposure.resolve(main.frameBufferId,GdynClientConfig.autoExposure(),System.nanoTime()); }
                    finally { RenderProfile.end(RenderTimers.Stage.HDR); }
                }
            } finally {
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER,bound);
            }
        } finally {
            original=0;
            filterLayers=false;
            inside=false;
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
