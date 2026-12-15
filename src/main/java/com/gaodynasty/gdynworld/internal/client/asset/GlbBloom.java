package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import static org.lwjgl.opengl.GL32C.*;

/** One emission buffer for all visible models. Never attach to or write the world's depth texture. */
public final class GlbBloom {
    private GlbBloom() {}
    private static final int[] targets=new int[3], textures=new int[4];
    private static int width,height,program,vao;
    private static boolean active,dirty,failed;
    private static long lastCapture;

    public static void begin(boolean enabled) {
        boolean allowed=enabled && !failed && GdynClientConfig.modelBloom();
        if(program!=0 && (!allowed || System.nanoTime()-lastCapture>=2_000_000_000L)) release();
        active=allowed;
        dirty=false;
    }

    public static boolean pending() { return dirty; }

    public static long bytes() {
        return 12L*width*height+16L*((width+1)/2)*((height+1)/2);
    }

    public static void finish(boolean mainView) {
        active=false;
        if(!mainView || !dirty) return;
        dirty=false;
        var main=Minecraft.getInstance().getMainRenderTarget();
        if(main.width!=width || main.height!=height || main.getDepthTextureId()<=0) return;
        try { composite(main.frameBufferId,main.getDepthTextureId()); }
        catch(RuntimeException ex) { disable(ex); }
    }

    private static void disable(RuntimeException ex) {
        release();
        failed=true;
        com.mojang.logging.LogUtils.getLogger().warn("GLB bloom disabled for this session",ex);
    }

    static void capture(int shader,GlbModel.Part part) {
        if(!active || RenderSystem.getProjectionMatrix().m33()!=0 || glIsEnabled(GL_STENCIL_TEST)
                || glIsEnabled(GL_SCISSOR_TEST) || glGetInteger(GL_SAMPLES)!=0) return;
        var main=Minecraft.getInstance().getMainRenderTarget();
        if(main.getDepthTextureId()<=0 || main.width<2 || main.height<2
                || (long)main.width*main.height>9_000_000L
                || glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING)!=main.frameBufferId) return;
        int pass=glGetUniformLocation(shader,"BloomPass");
        if(pass<0) return;
        try {
            if(!dirty) {
                prepare(main.width,main.height);
                lastCapture=System.nanoTime();
                dirty=true;
            }
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,targets[0]);
            glUniform1i(pass,1);
            GlbGpu.drawMesh(part);
        } catch(RuntimeException ex) { disable(ex); }
        finally {
            glUniform1i(pass,0);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,main.frameBufferId);
        }
    }

    static void prepare(int w,int h) {
        int bound=glGetInteger(GL_TEXTURE_BINDING_2D),dest=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            if(width!=w || height!=h) {
                boolean capturing=active;
                release();
                active=capturing;
                width=w;
                height=h;
                program=link();
                vao=glGenVertexArrays();
                glGenTextures(textures);
                glGenFramebuffers(targets);
                for(int i=0;i<4;i++) {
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
            glClearBufferfv(GL_DEPTH,0,new float[]{1});
        } finally {
            glBindTexture(GL_TEXTURE_2D,bound);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,dest);
        }
    }

    static int mask() { return targets[0]; }

    private static void toggle(int cap,boolean on) { if(on) glEnable(cap); else glDisable(cap); }

    static void composite(int dest,int depth) {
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
            glUniform1i(glGetUniformLocation(program,"scene"),2);
            glBindTexture(GL_TEXTURE_2D,depth);
            glActiveTexture(GL_TEXTURE1);
            glUniform1i(glGetUniformLocation(program,"emitter"),1);
            glBindTexture(GL_TEXTURE_2D,textures[3]);
            glActiveTexture(GL_TEXTURE0);
            pass(0,targets[1],textures[0]);
            // Detach sampled depth before writing to the world framebuffer.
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

    private static void pass(int mode,int target,int input) {
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,target);
        glBindTexture(GL_TEXTURE_2D,input);
        glUniform1i(glGetUniformLocation(program,"mode"),mode);
        glDrawArrays(GL_TRIANGLES,0,3);
        com.gaodynasty.gdynworld.internal.client.fx.RenderProfile.draw();
    }

    public static void release() {
        if(vao!=0) glDeleteVertexArrays(vao);
        if(program!=0) glDeleteProgram(program);
        glDeleteFramebuffers(targets);
        glDeleteTextures(textures);
        java.util.Arrays.fill(targets,0);
        java.util.Arrays.fill(textures,0);
        active=false;
        width=height=program=vao=0;
        dirty=failed=false;
    }

    private static int link() {
        int id=glCreateProgram();
        try {
            attach(id,GL_VERTEX_SHADER,"""
                #version 150
                out vec2 uv;
                void main(){
                    uv=vec2((gl_VertexID<<1)&2,gl_VertexID&2);
                    gl_Position=vec4(uv*2.0-1.0,0,1);
                }
                """);
            attach(id,GL_FRAGMENT_SHADER,"""
                #version 150
                uniform sampler2D source, emitter, scene;
                uniform int mode;
                in vec2 uv;
                out vec4 result;
                void main(){
                    ivec2 size=textureSize(source,0);
                    vec3 sum=vec3(0);
                    if(mode==0){
                        for(int i=0;i<4;i++){
                            ivec2 p=min(ivec2(gl_FragCoord.xy)*2+ivec2(i&1,i>>1),size-1);
                            if(texelFetch(emitter,p,0).r<=texelFetch(scene,p,0).r)
                                sum+=texelFetch(source,p,0).rgb*0.25;
                        }
                    }else{
                        vec2 d=(mode==1?vec2(1,0):vec2(0,1))/vec2(size);
                        sum=texture(source,uv).rgb*0.2;
                        for(int i=0;i<3;i++){
                            vec2 offset=d*(1.5+2.0*i);
                            sum+=(texture(source,uv+offset).rgb+texture(source,uv-offset).rgb)
                                *(i==0?0.23:i==1?0.12:0.05);
                        }
                        if(mode==2) {
                            sum*=0.72;
                            float peak=max(sum.r,max(sum.g,sum.b));
                            if(peak>0.25) sum*=(1.0-0.75*exp((0.25-peak)/0.75))/peak;
                        }
                    }
                    result=vec4(sum,0);
                }
                """);
            glLinkProgram(id);
            if(glGetProgrami(id,GL_LINK_STATUS)==0) throw new IllegalStateException(glGetProgramInfoLog(id));
            return id;
        } catch(RuntimeException ex) {
            glDeleteProgram(id);
            throw ex;
        }
    }

    private static void attach(int id,int type,String source) {
        int shader=glCreateShader(type);
        try {
            glShaderSource(shader,source);
            glCompileShader(shader);
            if(glGetShaderi(shader,GL_COMPILE_STATUS)==0) throw new IllegalStateException(glGetShaderInfoLog(shader));
            glAttachShader(id,shader);
        } finally { glDeleteShader(shader); }
    }
}
