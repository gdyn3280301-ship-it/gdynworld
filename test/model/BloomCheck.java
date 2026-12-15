package com.gaodynasty.gdynworld.internal.client.asset;

import static org.lwjgl.opengl.GL32C.*;

final class BloomCheck {
    static void check() {
        int depth=glGenTextures();
        glBindTexture(GL_TEXTURE_2D,depth);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        GlbBloom.mainPass.prepare(33,33);
        GlbBloom.mainPass.prepare(64,64);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,GlbBloom.mainPass.mask());
        glEnable(GL_SCISSOR_TEST);
        glScissor(30,30,4,4);
        glClearBufferfv(GL_COLOR,0,new float[]{1,0,0,1});
        glClearBufferfv(GL_DEPTH,0,new float[]{.5f});
        glDisable(GL_SCISSOR_TEST);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,0);
        int old=glGetInteger(GL_CURRENT_PROGRAM);
        for(float z:new float[]{.2f,.5f,.9f}) {
            float[] scene=new float[4096];
            java.util.Arrays.fill(scene,z);
            glTexImage2D(GL_TEXTURE_2D,0,GL_DEPTH_COMPONENT24,64,64,0,GL_DEPTH_COMPONENT,GL_FLOAT,scene);
            glClear(GL_COLOR_BUFFER_BIT);
            GlbBloom.mainPass.composite(0,depth);
            int[] px=new int[1];
            glReadPixels(36,32,1,1,GL_RGBA,GL_UNSIGNED_BYTE,px);
            int red=px[0]&255;
            System.out.println("depth "+z+" halo "+red);
            assert z<.5f?red==0:red>0;
            assert glGetInteger(GL_CURRENT_PROGRAM)==old;
            assert glGetInteger(GL_TEXTURE_BINDING_2D)==depth;
            assert glGetError()==0;
        }
        glBindFramebuffer(GL_FRAMEBUFFER,GlbBloom.mainPass.mask());
        glEnable(GL_SCISSOR_TEST);
        glScissor(30,30,4,4);
        glClearBufferfv(GL_COLOR,0,new float[]{4,0,0,1});
        glDisable(GL_SCISSOR_TEST);
        float[] hdr=new float[4];
        glReadPixels(32,32,1,1,GL_RGBA,GL_FLOAT,hdr);
        assert Math.abs(hdr[0]-4)<.01f:hdr[0];
        glBindFramebuffer(GL_FRAMEBUFFER,0);
        glClear(GL_COLOR_BUFFER_BIT);
        GlbBloom.mainPass.composite(0,depth);
        int[] bright=new int[1];
        glReadPixels(36,32,1,1,GL_RGBA,GL_UNSIGNED_BYTE,bright);
        assert (bright[0]&255)>24;
        System.out.println("PASS HDR emission "+hdr[0]+" halo "+(bright[0]&255));
        GlbBloom.mainPass.release();
        glDeleteTextures(depth);
    }
}