package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import static org.lwjgl.opengl.GL32C.*;

/** One emission buffer for all visible models. Never attach to or write the world's depth texture. */
public final class GlbBloom {
    private GlbBloom() {}
    static final com.gaodynasty.gdynworld.internal.client.fx.BloomTargets mainPass=new com.gaodynasty.gdynworld.internal.client.fx.BloomTargets(false);
    private static boolean active,dirty,failed;
    private static long lastCapture;

    public static void begin(boolean enabled) {
        boolean allowed=enabled && !failed && GdynClientConfig.modelBloom();
        if(mainPass.bytes()!=0 && (!allowed || System.nanoTime()-lastCapture>=2_000_000_000L)) release();
        active=allowed;
        dirty=false;
    }

    public static boolean pending() { return dirty; }

    public static long bytes() {
        return mainPass.bytes();
    }

    public static void finish(boolean mainView) {
        active=false;
        if(!mainView || !dirty) return;
        dirty=false;
        var main=Minecraft.getInstance().getMainRenderTarget();
        if(!mainPass.matches(main.width,main.height) || main.getDepthTextureId()<=0) return;
        try { mainPass.composite(main.frameBufferId,main.getDepthTextureId()); }
        catch(RuntimeException ex) { disable(ex); }
    }

    private static void disable(RuntimeException ex) {
        release();
        failed=true;
        com.mojang.logging.LogUtils.getLogger().warn("GLB bloom disabled for this session",ex);
    }

    static void capture(int shader,GlbModel.Part part,int count) {
        if(!active || RenderSystem.getProjectionMatrix().m33()!=0 || glIsEnabled(GL_STENCIL_TEST)
                || glIsEnabled(GL_SCISSOR_TEST) || glGetInteger(GL_SAMPLES)!=0) return;
        var main=Minecraft.getInstance().getMainRenderTarget();
        if(main.getDepthTextureId()<=0 || main.width<2 || main.height<2
                || (long)main.width*main.height>9_000_000L
                || glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)!=main.frameBufferId) return;
        int pass=glGetUniformLocation(shader,"ModelPass");
        if(pass<0) return;
        try {
            if(!dirty) {
                mainPass.prepare(main.width,main.height);
                lastCapture=System.nanoTime();
                dirty=true;
            }
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,mainPass.mask());
            glUniform1i(pass,1);
            GlbGpu.drawMesh(part,count);
        } catch(RuntimeException ex) { disable(ex); }
        finally {
            glUniform1i(pass,0);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,main.frameBufferId);
        }
    }

    public static void release() {
        mainPass.release();
        active=dirty=failed=false;
    }
}