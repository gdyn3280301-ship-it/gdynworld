package com.gaodynasty.gdynworld.internal.client.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import static org.lwjgl.opengl.GL32C.*;

/** Visible GLB material samples for the existing point-light pass. Own depth, never modify world attachments. */
public final class PbrBuffer {
    private static int fbo, surface, depth, width, height, pass, destination;
    private static boolean collecting, ready, failed, blend, dither;
    private static long used;
    private PbrBuffer() {}

    static int materialTexture() { return surface; }
    static int depthTexture() { return depth; }
    static long bytes() { return 12L*width*height; }

    static void begin(boolean enabled,long now) {
        ready=false;
        collecting=enabled && !failed;
        if(fbo!=0 && now-used>=2_000_000_000L) destroy();
    }

    static void finish() { collecting=false; }

    private static void destroy() {
        glDeleteFramebuffers(fbo);
        glDeleteTextures(surface);
        glDeleteTextures(depth);
        fbo=surface=depth=width=height=0;
        ready=false;
    }

    static void release() {
        destroy();
        collecting=failed=false;
    }

    static void prepare(int w,int h) {
        if(width!=w || height!=h) {
            destroy();
            int bound=glGetInteger(GL_TEXTURE_BINDING_2D), unpack=glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
            try {
                glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
                fbo=glGenFramebuffers();
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER,fbo);
                surface=PassState.texture(GL_RGBA16,w,h);
                PassState.attach(GL_COLOR_ATTACHMENT0,surface);
                depth=PassState.texture(GL_DEPTH_COMPONENT24,w,h);
                PassState.attach(GL_DEPTH_ATTACHMENT,depth);
                PassState.check();
                width=w;
                height=h;
            } finally {
                glBindTexture(GL_TEXTURE_2D,bound);
                glBindBuffer(GL_PIXEL_UNPACK_BUFFER,unpack);
            }
        } else glBindFramebuffer(GL_DRAW_FRAMEBUFFER,fbo);
        if(!ready) {
            glClearBufferfv(GL_DEPTH,0,new float[]{1});
            ready=true;
            used=System.nanoTime();
        }
    }

    public static boolean startPart(int program) {
        if(!collecting || RenderSystem.getProjectionMatrix().m33()!=0) return false;
        var main=Minecraft.getInstance().getMainRenderTarget();
        int w=main.width,h=main.height;
        if((long)w*h>4_200_000 || !SceneSnapshot.compatible(main.frameBufferId,w,h)
                || !glGetBoolean(GL_DEPTH_WRITEMASK) || !glIsEnabled(GL_DEPTH_TEST)) return false;
        pass=glGetUniformLocation(program,"ModelPass");
        if(pass<0) return false;
        destination=main.frameBufferId;
        blend=glIsEnabled(GL_BLEND);
        dither=glIsEnabled(GL_DITHER);
        try {
            prepare(w,h);
            glDisable(GL_BLEND);
            glDisable(GL_DITHER);
            glUniform1i(pass,2);
            return true;
        } catch(RuntimeException error) {
            endPart();
            destroy();
            failed=true;
            collecting=false;
            com.mojang.logging.LogUtils.getLogger().warn("GLB point-light materials unavailable",error);
            return false;
        }
    }

    public static void endPart() {
        glUniform1i(pass,0);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,destination);
        if(blend) glEnable(GL_BLEND);
        if(dither) glEnable(GL_DITHER);
    }

    static void bind(ShaderInstance shader) {
        var main=Minecraft.getInstance().getMainRenderTarget();
        boolean valid=ready && !collecting && main.width==width && main.height==height;
        shader.safeGetUniform("UseMaterial").set(valid?1:0);
        int fallback=RenderFrame.depthTexture();
        shader.setSampler("MaterialSampler",valid?materialTexture():fallback);
        shader.setSampler("MaterialDepth",valid?depthTexture():fallback);
    }
}
