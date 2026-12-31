package com.gaodynasty.gdynworld.internal.client.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import static org.lwjgl.opengl.GL32C.*;

/** Snapshot only the state touched by the private framebuffer passes. */
public final class PassState implements AutoCloseable {
    private final int target=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING), vao=glGetInteger(GL_VERTEX_ARRAY_BINDING),
            array=glGetInteger(GL_ARRAY_BUFFER_BINDING), shader=glGetInteger(GL_CURRENT_PROGRAM), unit=glGetInteger(GL_ACTIVE_TEXTURE),
            unpack=glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING), func=glGetInteger(GL_DEPTH_FUNC),
            src=glGetInteger(GL_BLEND_SRC_RGB), dst=glGetInteger(GL_BLEND_DST_RGB),
            srcA=glGetInteger(GL_BLEND_SRC_ALPHA), dstA=glGetInteger(GL_BLEND_DST_ALPHA),
            rgb=glGetInteger(GL_BLEND_EQUATION_RGB), alpha=glGetInteger(GL_BLEND_EQUATION_ALPHA);
    private final boolean depth=glIsEnabled(GL_DEPTH_TEST), blend=glIsEnabled(GL_BLEND),
            cull=glIsEnabled(GL_CULL_FACE), write=glGetBoolean(GL_DEPTH_WRITEMASK);
    private final int[] viewport=new int[4], bound;

    void uploadViewSize(int location) {
        if (location >= 0) glUniform2f(location, viewport[2], viewport[3]);
    }

    PassState() { this(2); }

    public PassState(int textureUnits) { this(textureUnits,true); }

    PassState(int textureUnits, boolean prepare) {
        bound = new int[textureUnits];
        glGetIntegerv(GL_VIEWPORT,viewport);
        for(int i=bound.length-1;i>=0;i--) {
            glActiveTexture(GL_TEXTURE0+i);
            bound[i]=glGetInteger(GL_TEXTURE_BINDING_2D);
        }
        if (!prepare) {
            glActiveTexture(unit);
            return;
        }
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
        glDisable(GL_BLEND);
        glDisable(GL_CULL_FACE);
        glDisable(GL_DEPTH_TEST);
    }

    private static void toggle(int cap,boolean on) { if(on) glEnable(cap); else glDisable(cap); }

    // Reconcile Minecraft's cached state as well as the actual driver bindings.
    void restoreRenderSystem() {
        if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
        if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
        if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
        RenderSystem.depthMask(write);
        RenderSystem.depthFunc(func);
        RenderSystem.blendFuncSeparate(src,dst,srcA,dstA);
        RenderSystem.viewport(viewport[0],viewport[1],viewport[2],viewport[3]);
        for (int i=0; i<bound.length; i++) {
            RenderSystem.activeTexture(GL_TEXTURE0+i);
            RenderSystem.bindTexture(bound[i]);
        }
        RenderSystem.activeTexture(unit);
    }

    public void close() {
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,target);
        glViewport(viewport[0],viewport[1],viewport[2],viewport[3]);
        glUseProgram(shader);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER,array);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER,unpack);
        for(int i=0;i<bound.length;i++) {
            glActiveTexture(GL_TEXTURE0+i);
            glBindTexture(GL_TEXTURE_2D,bound[i]);
        }
        glActiveTexture(unit);
        glDepthMask(write);
        glDepthFunc(func);
        glBlendFuncSeparate(src,dst,srcA,dstA);
        glBlendEquationSeparate(rgb,alpha);
        toggle(GL_BLEND,blend);
        toggle(GL_DEPTH_TEST,depth);
        toggle(GL_CULL_FACE,cull);
    }

    @FunctionalInterface
    interface Source { String read(String path) throws java.io.IOException; }

    static Source resources=path -> {
        var id=net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("gdynworld","shaders/pass/"+path);
        try(var input=net.minecraft.client.Minecraft.getInstance().getResourceManager().open(id)) {
            return new String(input.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        }
    };

    private record Stages(String vertex,String fragment) {}
    private static final java.util.Map<String,Stages> working=new java.util.HashMap<>();

    static void forgetSources() { working.clear(); }

    public static int program(String vertex,String fragment) { return program(vertex,fragment,"Position","Color","UV0"); }

    public static int program(String vertex,String fragment,String... attributes) {
        try {
            var stages=new Stages(resources.read(vertex+".vsh"),resources.read(fragment+".fsh"));
            int program=link(stages,attributes);
            working.put(fragment,stages);
            return program;
        } catch(java.io.IOException | RuntimeException ex) {
            var previous=working.get(fragment);
            if(previous==null) throw new IllegalStateException("Cannot load shader pass "+fragment,ex);
            com.mojang.logging.LogUtils.getLogger().warn("Shader pass {} failed, using previous sources",fragment,ex);
            return link(previous,attributes);
        }
    }

    static int sources(String vertex,String fragment,String... attributes) {
        return link(new Stages(vertex,fragment),attributes);
    }

    private static int link(Stages stages,String... attributes) {
        int p=glCreateProgram();
        try {
            compile(p,GL_VERTEX_SHADER,stages.vertex);
            compile(p,GL_FRAGMENT_SHADER,stages.fragment);
            for(int i=0;i<attributes.length;i++) glBindAttribLocation(p,i,attributes[i]);
            glBindFragDataLocation(p,0,"result");
            glBindFragDataLocation(p,1,"bloomColor");
            glBindFragDataLocation(p,1,"surface");
            glBindFragDataLocation(p,2,"lighting");
            glLinkProgram(p);
            if(glGetProgrami(p,GL_LINK_STATUS)==0) throw new IllegalStateException(glGetProgramInfoLog(p));
            return p;
        } catch(RuntimeException e) {
            glDeleteProgram(p);
            throw e;
        }
    }

    static void compile(int program,int type,String source) {
        int s=glCreateShader(type);
        try {
            glShaderSource(s,source);
            glCompileShader(s);
            if(glGetShaderi(s,GL_COMPILE_STATUS)==0) throw new IllegalStateException(glGetShaderInfoLog(s));
            glAttachShader(program,s);
        } finally { glDeleteShader(s); }
    }

    static int texture(int format,int w,int h) {
        int id=glGenTextures();
        glBindTexture(GL_TEXTURE_2D,id);
        boolean depth=format==GL_DEPTH_COMPONENT24;
        glTexImage2D(GL_TEXTURE_2D,0,format,w,h,0,depth?GL_DEPTH_COMPONENT:GL_RGBA,GL_FLOAT,0L);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,depth?GL_NEAREST:GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,depth?GL_NEAREST:GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        return id;
    }

    static void attach(int slot,int texture) {
        glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER,slot,GL_TEXTURE_2D,texture,0);
    }

    static void check() {
        if(glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException("Incomplete world pass framebuffer");
    }
}
