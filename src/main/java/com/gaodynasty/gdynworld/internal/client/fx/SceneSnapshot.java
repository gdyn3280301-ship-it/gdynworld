package com.gaodynasty.gdynworld.internal.client.fx;

import static org.lwjgl.opengl.GL32C.*;

/** Private read-only inputs for scene shaders. Never change attachments on the caller's framebuffer. */
final class SceneSnapshot implements AutoCloseable {
    private int width,height,source,depthSource,buffer,color,depth,copied;

    private boolean floating;
    private int depthBytes;

    long bytes() {
        return (long)width*height*((color==0?0:floating?8:4)+(depth==0?0:depthBytes));
    }

    private long used;

    void begin(boolean enabled,long now) {
        invalidate();
        if(buffer!=0 && (!enabled || now-used>=2_000_000_000L || (floating && !WorldPass.hdr()))) close();
    }

    void invalidateColor() { copied&=~GL_COLOR_BUFFER_BIT; }
    void invalidate() { copied=0; }
    int color() { return color; }
    int depth() { return depth; }

    static boolean compatible(int main,int w,int h) {
        if(main<=0 || w<=0 || h<=0 || glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)!=main
                || glIsEnabled(GL_SCISSOR_TEST) || glIsEnabled(GL_STENCIL_TEST)
                || glGetInteger(GL_SAMPLES)!=0) return false;
        try(var stack=org.lwjgl.system.MemoryStack.stackPush()) {
            var viewport=stack.mallocInt(4);
            glGetIntegerv(GL_VIEWPORT,viewport);
            return viewport.get(0)==0 && viewport.get(1)==0 && viewport.get(2)==w && viewport.get(3)==h;
        }
    }

    boolean copy(int main,int w,int h,int sceneDepth,int requested) {
        used=System.nanoTime();
        boolean hdr=WorldPass.hdr();
        if(source!=main || (!floating && hdr) || width!=w || height!=h || depthSource!=sceneDepth) {
            close();
            floating=hdr;
            width=w;
            height=h;
            source=main;
            depthSource=sceneDepth;
        }
        int mask=requested&~copied;
        if(mask==0) return true;
        boolean needsDepth=(mask&GL_DEPTH_BUFFER_BIT)!=0;
        if(needsDepth && (sceneDepth<=0 || glGetFramebufferAttachmentParameteri(GL_DRAW_FRAMEBUFFER,
                GL_DEPTH_ATTACHMENT,GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE)!=GL_TEXTURE ||
                glGetFramebufferAttachmentParameteri(GL_DRAW_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,
                        GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME)!=sceneDepth)) return false;
        int read=glGetInteger(GL_READ_FRAMEBUFFER_BINDING),tex=glGetInteger(GL_TEXTURE_BINDING_2D);
        int unpack=glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        try {
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
            if(buffer==0) buffer=glGenFramebuffers();
            glBindFramebuffer(GL_READ_FRAMEBUFFER,main);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,buffer);
            if((mask&GL_COLOR_BUFFER_BIT)!=0 && color==0) {
                color=attach(GL_COLOR_ATTACHMENT0,floating?GL_RGBA16F:GL_RGBA8,GL_RGBA,GL_UNSIGNED_BYTE,GL_LINEAR);
            }
            if(needsDepth && depth==0) {
                glBindTexture(GL_TEXTURE_2D,sceneDepth);
                int format=glGetTexLevelParameteri(GL_TEXTURE_2D,0,GL_TEXTURE_INTERNAL_FORMAT);
                depthBytes=format==GL_DEPTH32F_STENCIL8?8:format==GL_DEPTH_COMPONENT16?2:4;
                depth=switch(format) {
                    case GL_DEPTH_COMPONENT, GL_DEPTH_COMPONENT16, GL_DEPTH_COMPONENT24, GL_DEPTH_COMPONENT32,
                         GL_DEPTH_COMPONENT32F -> attach(GL_DEPTH_ATTACHMENT,format,GL_DEPTH_COMPONENT,GL_FLOAT,GL_NEAREST);
                    case GL_DEPTH24_STENCIL8, GL_DEPTH32F_STENCIL8 -> attach(GL_DEPTH_STENCIL_ATTACHMENT,
                            format,GL_DEPTH_STENCIL,format==GL_DEPTH24_STENCIL8?GL_UNSIGNED_INT_24_8:
                            GL_FLOAT_32_UNSIGNED_INT_24_8_REV,GL_NEAREST);
                    default -> 0;
                };
                if(depth==0) return false;
            }
            glDrawBuffer(color==0?GL_NONE:GL_COLOR_ATTACHMENT0);
            glBindFramebuffer(GL_READ_FRAMEBUFFER,buffer);
            glReadBuffer(color==0?GL_NONE:GL_COLOR_ATTACHMENT0);
            glBindFramebuffer(GL_READ_FRAMEBUFFER,main);
            if(glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE) return false;
            if((mask&GL_COLOR_BUFFER_BIT)!=0 && glGetInteger(GL_READ_BUFFER)!=GL_COLOR_ATTACHMENT0) return false;
            glBlitFramebuffer(0,0,w,h,0,0,w,h,mask,GL_NEAREST);
            RenderProfile.blit();
            copied|=mask;
            return true;
        } finally {
            glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,main);
            glBindTexture(GL_TEXTURE_2D,tex);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER,unpack);
        }
    }

    private int attach(int attachment,int internal,int format,int type,int filter) {
        int texture=glGenTextures();
        glBindTexture(GL_TEXTURE_2D,texture);
        glTexImage2D(GL_TEXTURE_2D,0,internal,width,height,0,format,type,0L);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,filter);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,filter);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER,attachment,GL_TEXTURE_2D,texture,0);
        return texture;
    }

    @Override public void close() {
        if(buffer!=0) glDeleteFramebuffers(buffer);
        if(depth!=0) glDeleteTextures(depth);
        if(color!=0) glDeleteTextures(color);
        buffer=color=depth=copied=0;
        source=depthSource=width=height=0;
        floating=false;
    }
}
