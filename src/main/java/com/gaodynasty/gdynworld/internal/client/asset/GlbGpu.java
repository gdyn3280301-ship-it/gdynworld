package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.ScriptModel;
import static com.gaodynasty.gdynworld.api.script.ScriptMaterial.Channel.*;
import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.fx.ShaderFx;
import com.gaodynasty.gdynworld.internal.client.fx.PbrBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.util.IdentityHashMap;
import java.util.List;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw.GlbInstance;
import net.minecraft.world.phys.Vec3;
import java.util.function.Function;

import static org.lwjgl.opengl.GL32C.*;

/** One immutable mesh per primitive and one palette buffer per skin or rigid node. Render thread only. */
final class GlbGpu implements AutoCloseable {
    private static final ResourceLocation PROGRAM=ResourceLocation.fromNamespaceAndPath("gdynworld","glb_skin");
    private static final int STRIDE=16*Float.BYTES;
    private static final int PALETTE_BYTES=256*16*Float.BYTES;
    private final IdentityHashMap<GlbModel.Part,Mesh> meshes=new IdentityHashMap<>();
    private final IdentityHashMap<Object,Palette> palettes=new IdentityHashMap<>();
    private ShaderInstance shader;
    private GlbFrames frames;
    boolean computed(int instance) { return frames!=null && frames.computed(instance); }
    private boolean supportsFrames;
    private final Palette roots=new Palette();
    private static final Matrix4f DENT=new Matrix4f();
    /** Context limit, queried once. */
    private static int maxBlock=-1;
    String fallback;

    static boolean enabled(MultiBufferSource buffers) {
        return RenderSystem.isOnRenderThread() && buffers==Minecraft.getInstance().renderBuffers().bufferSource()
                && RenderMode.custom();
    }

    static void pack(GlbModel.Part part,FloatBuffer out) {
        var binding=part.binding();
        var data=part.source();
        for(int i=0;i<data.length;i+=8) {
            out.put(data,i,8);
            if(binding==null) {
                out.put(0).put(0).put(0).put(0);
                out.put(1).put(0).put(0).put(0);
            } else {
                for(int j=0;j<4;j++) out.put(binding.joints()[i/2+j]);
                out.put(binding.weights(),i/2,4);
            }
        }
        out.flip();
    }

    private static final class Mesh {
        int vao,vbo,ebo;
        void upload(GlbModel.Part part,int program) {
            vao=glGenVertexArrays();
            glBindVertexArray(vao);
            vbo=glGenBuffers();
            glBindBuffer(GL_ARRAY_BUFFER,vbo);
            var data=MemoryUtil.memAllocFloat(part.source().length*2);
            try {
                pack(part,data);
                glBufferData(GL_ARRAY_BUFFER,data,GL_STATIC_DRAW);
            } finally { MemoryUtil.memFree(data); }
            attribute(program,"Position",3,0);
            attribute(program,"UV0",2,3);
            attribute(program,"Normal",3,5);
            attribute(program,"Joints",4,8);
            attribute(program,"Weights",4,12);
            if(part.indices()!=null) {
                ebo=glGenBuffers();
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,ebo);
                glBufferData(GL_ELEMENT_ARRAY_BUFFER,part.indices(),GL_STATIC_DRAW);
            }
        }
        private static void attribute(int program,String name,int size,int offset) {
            int location=glGetAttribLocation(program,name);
            if(location<0) throw new IllegalStateException("Missing GLB attribute "+name);
            glEnableVertexAttribArray(location);
            glVertexAttribPointer(location,size,GL_FLOAT,false,STRIDE,(long)offset*4);
        }
        void free() {
            if(vao!=0) glDeleteVertexArrays(vao);
            if(vbo!=0) glDeleteBuffers(vbo);
            if(ebo!=0) glDeleteBuffers(ebo);
        }
    }

    record Attachments(Matrix4f[] roots,int start,int count) {}

    private static final class Palette {
        int buffer;
        long uploaded=-1;
        void bind(GlbModel.Part part,long version,List<GlbInstance> copies,Vec3 camera,Matrix4f mount,GlbFrames animation,Attachments attached) {
            if(buffer==0) {
                buffer=glGenBuffers();
                glBindBuffer(GL_UNIFORM_BUFFER,buffer);
                glBufferData(GL_UNIFORM_BUFFER,PALETTE_BYTES,GL_DYNAMIC_DRAW);
            }
            glBindBufferBase(GL_UNIFORM_BUFFER,0,buffer);
            if (attached!=null) {
                try (var stack=MemoryStack.stackPush()) {
                    var data=stack.mallocFloat(16*attached.count);
                    for (int i=0;i<attached.count;i++) {
                        attached.roots[attached.start+i].get(16*i,data);
                        data.put(16*i+3,animation.row(i));
                    }
                    glBufferSubData(GL_UNIFORM_BUFFER,0,data);
                }
                uploaded=-1;
                return;
            }
            if(copies!=null) {
                // One camera-relative matrix per copy. In BAT mode its affine bottom
                // row has a free component for the texture row, restored in glb_skin.vsh.
                try(var stack=MemoryStack.stackPush()) {
                    var data=stack.mallocFloat(16*copies.size());
                    var matrix=new Matrix4f();
                    var q=new org.joml.Quaternionf();
                    int offset=0;
                    for(var copy:copies) {
                        var p=copy.position();
                        q.set((float)copy.x(),(float)copy.y(),(float)copy.z(),(float)copy.w()).normalize().mul(1,0,0,0);
                        matrix.translation((float)(p.x-camera.x),(float)(p.y-camera.y),(float)(p.z-camera.z))
                                .rotate(q).mul(mount);
                        if (animation==null) matrix.mul(part.node().world);
                        matrix.get(offset,data);
                        if (animation!=null) data.put(offset+3,animation.row(offset/16));
                        offset+=16;
                    }
                    glBufferSubData(GL_UNIFORM_BUFFER,0,data);
                }
                uploaded=-1;
                return;
            }
            if(uploaded==version) return;
            try(var stack=MemoryStack.stackPush()) {
                Matrix4f[] bones=part.binding()==null?null:part.binding().skin().palette();
                var matrices=stack.mallocFloat(bones==null?16:bones.length*16);
                if(bones==null) part.node().world.get(0,matrices);
                else for(int i=0;i<bones.length;i++) bones[i].get(i*16,matrices);
                glBufferSubData(GL_UNIFORM_BUFFER,0,matrices);
            }
            uploaded=version;
        }
    }

    boolean draw(List<GlbModel.Part> parts,PoseStack.Pose pose,long version,int light,ResourceLocation override,
                 ScriptModel def,double seconds,Function<byte[],ResourceLocation> texture) {
        return draw(parts,pose,version,light,override,def,seconds,texture,null,null,null,null,null);
    }
    boolean draw(List<GlbModel.Part> parts,PoseStack.Pose pose,long version,int light,ResourceLocation override,
                 ScriptModel def,double seconds,Function<byte[],ResourceLocation> texture,List<GlbInstance> copies,Vec3 camera,GlbModel animated,
                 GlbModel.InstanceFrame[] samples,Attachments attached) {
        int count=attached!=null?attached.count:copies==null?1:copies.size();
        var mount=copies==null?null:mount(def);
        if(count<1 || count>256) throw new IllegalArgumentException("Invalid GLB batch");
        // Keep translucent sorting and special buffer providers on Minecraft's normal path.
        for(var part:parts) if(part.material().translucent()) { fallback="blend"; return false; }
        var program=ShaderFx.modelShader(PROGRAM);
        if(program==null) { fallback="shader"; return false; }
        if(shader!=program) {
            close();
            int block=glGetUniformBlockIndex(program.getId(),"Bones");
            if(maxBlock<0) maxBlock=glGetInteger(GL_MAX_UNIFORM_BLOCK_SIZE);
            if(block==GL_INVALID_INDEX || maxBlock<PALETTE_BYTES) {
                fallback="palette";
                return false;
            }
            glUniformBlockBinding(program.getId(),block,0);
            supportsFrames=glGetUniformLocation(program.getId(),"BoneBase")>=0
                    && glGetUniformLocation(program.getId(),"Sampler6")>=0;
            shader=program;
        }

        GlbFrames atlas=null;
        if (animated!=null) {
            if (!supportsFrames) { fallback="animation shader"; return false; }
            if (frames==null) frames=new GlbFrames(parts);
            if (!frames.prepare(animated,samples,attached==null?0:attached.start,count)) { fallback="animation budget"; return false; }
            atlas=frames;
        }

        // No glGet* round trips here. Vanilla tracks its immediate VAO in BufferUploader and binds its own
        // buffers before every upload; nothing else in the game uses uniform buffer binding 0.
        var mc=Minecraft.getInstance();
        var textures=mc.getTextureManager();
        RenderType active=null;
        boolean defaults=false;
        try {
            for(var part:parts) {
                var mesh=meshes.computeIfAbsent(part,k->new Mesh());
                if(mesh.vao==0) mesh.upload(part,shader.getId());
            }
            Palette previous=null;
            for(var part:parts) {
                Object key=part.binding()==null?part.node():part.binding().skin();
                var palette=atlas!=null ? roots : palettes.computeIfAbsent(key,k->new Palette());
                if(previous!=palette) palette.bind(part,version,copies,camera,mount,atlas,attached);
                previous=palette;
                var material=part.material();
                var style=def.materials().get(material.name());
                var base=ClientAssets.materialMap(style,ALBEDO);
                if(base==null) base=override==null?texture.apply(material.diffuse()):override;
                double amount=material.intensity(style,seconds);
                int glow=material.lightColor(style,seconds,amount);
                var mask=glow==0?base:ClientAssets.materialMap(style,EMISSION);
                if(mask==null) mask=texture.apply(material.mask());
                var surface=material.surface();
                var mr=ClientAssets.materialMap(style,METALLIC_ROUGHNESS);
                var normal=ClientAssets.materialMap(style,NORMAL);
                var ao=ClientAssets.materialMap(style,OCCLUSION);
                if(surface!=null) {
                    if(mr==null && surface.metallicRoughness()!=null) mr=texture.apply(surface.metallicRoughness());
                    if(normal==null && surface.normal()!=null) normal=texture.apply(surface.normal());
                    if(ao==null && surface.occlusion()!=null) ao=texture.apply(surface.occlusion());
                }
                // Render types are cached per texture: parts sharing a base texture share one state setup.
                var layer=RenderType.entityCutoutNoCull(base);
                if(layer!=active) {
                    if(active!=null) active.clearRenderState();
                    active=layer;
                    layer.setupRenderState();
                    if(!defaults) {
                        shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLES,RenderSystem.getModelViewMatrix(),
                                RenderSystem.getProjectionMatrix(),mc.getWindow());
                        shader.safeGetUniform("Pose").set(pose.pose());
                        shader.safeGetUniform("PoseNormal").set(pose.normal());
                        shader.safeGetUniform("PackedLight").set(light&65535,light>>>16);
                        int dents=copies==null && attached==null?GlbDents.count():0;
                        shader.safeGetUniform("DentCount").set(dents);
                        for(int i=0;i*2<dents;i++) shader.safeGetUniform("Dents"+i).set(GlbDents.pack(i,DENT));
                        defaults=true;
                    } else shader.setSampler("Sampler0",RenderSystem.getShaderTexture(0));
                }
                shader.setSampler("Sampler1",textures.getTexture(mask));
                shader.setSampler("Sampler6",atlas==null ? 0 : atlas.texture());
                shader.safeGetUniform("BoneBase").set(atlas==null ? 0 : 1+atlas.offset(part));
                shader.setSampler("Sampler3",textures.getTexture(mr==null?base:mr));
                shader.setSampler("Sampler4",textures.getTexture(normal==null?base:normal));
                shader.setSampler("Sampler5",textures.getTexture(ao==null?base:ao));
                if(surface==null) shader.safeGetUniform("Surface").set(mr!=null?1f:normal!=null || ao!=null?0f:-1f,
                        1f,normal==null?0f:1f,ao==null?0f:1f);
                else shader.safeGetUniform("Surface").set(surface.metal(),surface.rough(),
                        normal==null?0f:surface.normalScale(),
                        ao==null?0f:surface.aoStrength());
                if(copies==null && attached==null && GlbDents.count()>0) shader.safeGetUniform("DentSpace").set(part.dentSpace());
                shader.safeGetUniform("HasMetalMap").set(mr!=null?1:0);
                color("BaseColor",material.baseColor(style));
                // RGB is display-referred for the base pass. W restores emission energy for bloom.
                float gain=glow==0?0:(float)(amount/-Math.expm1(-amount));
                shader.safeGetUniform("Emission").set((glow>>16&255)/255f,(glow>>8&255)/255f,(glow&255)/255f,gain);
                shader.apply();
                glBindVertexArray(meshes.get(part).vao);
                drawMesh(part,count);
                if((surface!=null || mr!=null || normal!=null || ao!=null) && PbrBuffer.startPart(shader.getId())) {
                    try { drawMesh(part,count); }
                    finally { PbrBuffer.endPart(); }
                }
                if(glow!=0) GlbBloom.capture(shader.getId(),part,count);
            }
            return true;
        } finally {
            if(defaults) shader.clear();
            if(active!=null) active.clearRenderState();
            glBindVertexArray(0);
            BufferUploader.invalidate();
            glBindBuffer(GL_ARRAY_BUFFER,0);
            glBindBufferBase(GL_UNIFORM_BUFFER,0,0);
            glBindBuffer(GL_UNIFORM_BUFFER,0);
        }
    }

    /** 挂载的位移、转角、缩放，和一个个画时 ClientModels.drawAttached 叠的一样。 */
    static Matrix4f mount(ScriptModel def) {
        var p=def.offset();
        var r=def.rotation();
        return new Matrix4f().translation((float)(p.x/16),(float)(p.y/16),(float)(p.z/16))
                .rotateZYX((float)Math.toRadians(r.z),(float)Math.toRadians(r.y),(float)Math.toRadians(r.x)).scale((float)def.scale());
    }

    static void drawMesh(GlbModel.Part part,int count) {
        com.gaodynasty.gdynworld.internal.client.fx.RenderProfile.draw();
        if(count>1) {
            if(part.indices()==null) glDrawArraysInstanced(GL_TRIANGLES,0,part.source().length/8,count);
            else glDrawElementsInstanced(GL_TRIANGLES,part.indices().length,GL_UNSIGNED_INT,0L,count);
        } else if(part.indices()==null) glDrawArrays(GL_TRIANGLES,0,part.source().length/8);
        else glDrawElements(GL_TRIANGLES,part.indices().length,GL_UNSIGNED_INT,0L);
    }

    private void color(String name,int color) {
        shader.safeGetUniform(name).set((color>>16&255)/255f,(color>>8&255)/255f,(color&255)/255f,(color>>>24)/255f);
    }

    @Override public void close() {
        meshes.values().forEach(Mesh::free);
        palettes.values().forEach(p->{ if(p.buffer!=0) glDeleteBuffers(p.buffer); });
        if (frames!=null) { frames.close(); frames=null; }
        if (roots.buffer!=0) { glDeleteBuffers(roots.buffer); roots.buffer=0; }
        meshes.clear();
        palettes.clear();
        shader=null;
    }
}
