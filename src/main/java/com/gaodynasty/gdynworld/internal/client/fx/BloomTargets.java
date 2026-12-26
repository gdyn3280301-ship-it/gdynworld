package com.gaodynasty.gdynworld.internal.client.fx;

import static org.lwjgl.opengl.GL32C.*;

/** Main capture owns depth. Secondary emission shares the camera depth test via MRT. */
public final class BloomTargets {
    private final int[] targets=new int[3], textures=new int[4];
    private int width,height,program,vao;
    private int locScene, locEmitter, locMode;
    private final boolean secondary;

    public BloomTargets(boolean secondary) { this.secondary=secondary; }
    public int emission() { return textures[0]; }
    public boolean matches(int w,int h) { return width==w && height==h; }
    public long bytes() {
        return (secondary?8L:12L)*width*height+16L*((width+1)/2)*((height+1)/2);
    }

    public void prepare(int w,int h) {
        int bound=glGetInteger(GL_TEXTURE_BINDING_2D),dest=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            if(width!=w || height!=h) {
                release();
                width=w;
                height=h;
                program=PassState.program("fullscreen","bloom");
                locScene = glGetUniformLocation(program, "scene");
                locEmitter = glGetUniformLocation(program, "emitter");
                locMode = glGetUniformLocation(program, "mode");
                vao=glGenVertexArrays();
                glGenTextures(textures);
                glGenFramebuffers(targets);
                for(int i=0;i<(secondary?3:4);i++) {
                    boolean depth=i==3;
                    int divisor=i==1 || i==2?2:1;
                    glBindTexture(GL_TEXTURE_2D,textures[i]);
                    glTexImage2D(GL_TEXTURE_2D,0,depth?GL_DEPTH_COMPONENT24:GL_RGBA16F,
                            (w+divisor-1)/divisor,(h+divisor-1)/divisor,0,
                            depth?GL_DEPTH_COMPONENT:GL_RGBA,GL_UNSIGNED_INT,0L);
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,depth?GL_NEAREST:GL_LINEAR);
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,depth?GL_NEAREST:GL_LINEAR);
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
                    glBindFramebuffer(GL_DRAW_FRAMEBUFFER,targets[depth?0:i]);
                    glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER,depth?GL_DEPTH_ATTACHMENT:GL_COLOR_ATTACHMENT0,
                            GL_TEXTURE_2D,textures[i],0);
                    if(glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)
                        throw new IllegalStateException("Incomplete bloom target");
                }
            }
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,targets[0]);
            glClearBufferfv(GL_COLOR,0,new float[4]);
            if(!secondary) glClearBufferfv(GL_DEPTH,0,new float[]{1});
        } finally {
            glBindTexture(GL_TEXTURE_2D,bound);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,dest);
        }
    }

    public int mask() { return targets[0]; }

    private static void toggle(int cap,boolean on) { if(on) glEnable(cap); else glDisable(cap); }

    public void composite(int dest,int depth) {
        int old=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING),shader=glGetInteger(GL_CURRENT_PROGRAM);
        int vertex=glGetInteger(GL_VERTEX_ARRAY_BINDING),unit=glGetInteger(GL_ACTIVE_TEXTURE);
        int[] view=new int[4],bound=new int[3];
        glGetIntegerv(GL_VIEWPORT,view);
        boolean test=glIsEnabled(GL_DEPTH_TEST),blend=glIsEnabled(GL_BLEND),cull=glIsEnabled(GL_CULL_FACE);
        int sr=glGetInteger(GL_BLEND_SRC_RGB),dr=glGetInteger(GL_BLEND_DST_RGB);
        int sa=glGetInteger(GL_BLEND_SRC_ALPHA),da=glGetInteger(GL_BLEND_DST_ALPHA);
        int rgb=glGetInteger(GL_BLEND_EQUATION_RGB),alpha=glGetInteger(GL_BLEND_EQUATION_ALPHA);
        for(int i=0;i<3;i++) {
            glActiveTexture(GL_TEXTURE0+i);
            bound[i]=glGetInteger(GL_TEXTURE_BINDING_2D);
        }
        try {
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_BLEND);
            glDisable(GL_CULL_FACE);
            glUseProgram(program);
            glBindVertexArray(vao);
            glViewport(0,0,(width+1)/2,(height+1)/2);
            glUniform1i(locScene,2);
            glBindTexture(GL_TEXTURE_2D,depth);
            glActiveTexture(GL_TEXTURE1);
            glUniform1i(locEmitter,1);
            glBindTexture(GL_TEXTURE_2D,secondary?depth:textures[3]);
            glActiveTexture(GL_TEXTURE0);
            pass(0,targets[1],textures[0]);
            // Detach sampled depth before writing to the world framebuffer.
            if(secondary) {
                glActiveTexture(GL_TEXTURE1);
                glBindTexture(GL_TEXTURE_2D,0);
            }
            glActiveTexture(GL_TEXTURE2);
            glBindTexture(GL_TEXTURE_2D,0);
            glActiveTexture(GL_TEXTURE0);
            pass(1,targets[2],textures[1]);
            glViewport(0,0,width,height);
            glEnable(GL_BLEND);
            glBlendEquation(GL_FUNC_ADD);
            glBlendFuncSeparate(GL_ONE,GL_ONE,GL_ZERO,GL_ONE);
            pass(2,dest,textures[2]);
        } finally {
            glBlendEquationSeparate(rgb,alpha);
            glBlendFuncSeparate(sr,dr,sa,da);
            toggle(GL_DEPTH_TEST,test);
            toggle(GL_BLEND,blend);
            toggle(GL_CULL_FACE,cull);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,old);
            glViewport(view[0],view[1],view[2],view[3]);
            glUseProgram(shader);
            glBindVertexArray(vertex);
            for(int i=0;i<3;i++) {
                glActiveTexture(GL_TEXTURE0+i);
                glBindTexture(GL_TEXTURE_2D,bound[i]);
            }
            glActiveTexture(unit);
        }
    }

    private void pass(int mode,int target,int input) {
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,target);
        glBindTexture(GL_TEXTURE_2D,input);
        glUniform1i(locMode,mode);
        glDrawArrays(GL_TRIANGLES,0,3);
        com.gaodynasty.gdynworld.internal.client.fx.RenderProfile.draw();
    }

    public void release() {
        if(vao!=0) glDeleteVertexArrays(vao);
        if(program!=0) glDeleteProgram(program);
        glDeleteFramebuffers(targets);
        glDeleteTextures(textures);
        java.util.Arrays.fill(targets,0);
        java.util.Arrays.fill(textures,0);
        width=height=program=vao=0;
    }
}
