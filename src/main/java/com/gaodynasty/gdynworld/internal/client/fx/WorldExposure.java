package com.gaodynasty.gdynworld.internal.client.fx;

import static org.lwjgl.opengl.GL32C.*;

/** The scene stays on the GPU. A single blended float texel stores the adapted exposure. */
final class WorldExposure {
    private static int hdr, meter, target, program, vao, width, height;
    private static int locScene, locExposure, locAdaptation, locMeasure;
    private static long last;

    static int prepare(int w,int h) {
        if(hdr!=0 && width==w && height==h) return hdr;
        release();
        try(var state=new PassState()) {
            width=w;
            height=h;
            program=PassState.program("fullscreen","exposure");
            locScene = glGetUniformLocation(program, "scene");
            locExposure = glGetUniformLocation(program, "exposure");
            locAdaptation = glGetUniformLocation(program, "adaptation");
            locMeasure = glGetUniformLocation(program, "measure");
            vao=glGenVertexArrays();
            hdr=PassState.texture(GL_RGBA16F,w,h);
            meter=PassState.texture(GL_R16F,1,1);
            target=glGenFramebuffers();
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,target);
            PassState.attach(GL_COLOR_ATTACHMENT0,meter);
            PassState.check();
            glClearBufferfv(GL_COLOR,0,new float[]{1,0,0,1});
            return hdr;
        } catch(RuntimeException e) { release(); throw e; }
    }

    static void resolve(int destination,boolean auto,long now) {
        try(var state=new PassState()) {
            glUseProgram(program);
            glBindVertexArray(vao);
            glBindTexture(GL_TEXTURE_2D,hdr);
            glUniform1i(locScene,0);
            glUniform1i(locExposure,1);
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D,0);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,target);
            glViewport(0,0,1,1);
            if(auto) {
                double dt=Math.clamp((now-last)*1e-9,0,0.15);
                float amount=last==0?1:(float)-Math.expm1(-dt*1.8);
                glUniform1f(locAdaptation,amount);
                glUniform1i(locMeasure,1);
                glEnable(GL_BLEND);
                glBlendEquation(GL_FUNC_ADD);
                glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
                glDrawArrays(GL_TRIANGLES,0,3);
                RenderProfile.draw();
                glDisable(GL_BLEND);
                last=now;
            } else {
                glClearBufferfv(GL_COLOR,0,new float[]{1,0,0,1});
                last=0;
            }
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,destination);
            glViewport(0,0,width,height);
            glBindTexture(GL_TEXTURE_2D,meter);
            glUniform1i(locMeasure,0);
            glDrawArrays(GL_TRIANGLES,0,3);
            RenderProfile.draw();
        }
    }

    /** 脚本自己压过亮度了：原样抄。 */
    static void copy(int destination) {
        try(var state=new PassState()) {
            glUseProgram(program);
            glBindVertexArray(vao);
            glBindTexture(GL_TEXTURE_2D,hdr);
            glUniform1i(locScene,0);
            glUniform1i(locExposure,1);
            glUniform1i(locMeasure,2);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,destination);
            glViewport(0,0,width,height);
            glDrawArrays(GL_TRIANGLES,0,3);
            RenderProfile.draw();
            last=0;
        }
    }

    static int meterTexture() { return meter; }

    static long bytes() { return hdr==0?0:8L*width*height+2; }

    static void release() {
        if(program!=0) glDeleteProgram(program);
        if(vao!=0) glDeleteVertexArrays(vao);
        glDeleteFramebuffers(target);
        glDeleteTextures(hdr);
        glDeleteTextures(meter);
        program=vao=target=hdr=meter=0;
        last=0;
    }
}
