package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL;
import java.io.IOException;
import java.nio.FloatBuffer;
import java.util.*;
import static org.lwjgl.opengl.GL33C.*;

/** Private GL objects, no script-owned GL state. Render thread only. */
public final class InstancePass implements AutoCloseable {
    private static final Set<InstancePass> LIVE=new HashSet<>();
    private static final String[] ATTR={"Position","UV0","Color","Normal","iCol0","iCol1","iCol2","iCol3",
            "iPositionLight","iTint","aData0","aData1","aData2","aData3"};
    private final ResourceLocation model,texture,animation,shader;
    private final float[] mesh, matrix=new float[16];
    private final int slots,stride;
    private int vao,geometry,rows,program,vertices,capacity;
    private int vp,offset,time,textured,fogRange,fogColor;
    private FloatBuffer staging;
    private boolean failed;

    public InstancePass(ResourceLocation model,float[] mesh,ResourceLocation texture,ResourceLocation animation,ResourceLocation shader,int slots) {
        this.model=model; this.mesh=mesh; this.animation=animation; this.shader=shader; this.slots=slots;
        this.texture=texture==null && model!=null ? TextureAtlas.LOCATION_BLOCKS : texture;
        stride=24+4*slots;
    }

    private String source(String suffix) throws IOException {
        ResourceLocation path=shader.withPath("shaders/instanced/"+shader.getPath()+suffix);
        try (var in=Minecraft.getInstance().getResourceManager().open(path)) {
            return new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static void vertex(it.unimi.dsi.fastutil.floats.FloatArrayList out,float x,float y,float z,
                               float u,float v,int color,float nx,float ny,float nz) {
        out.add(x); out.add(y); out.add(z); out.add(u); out.add(v);
        out.add((color>>16&255)/255f); out.add((color>>8&255)/255f);
        out.add((color&255)/255f); out.add((color>>>24)/255f);
        out.add(nx); out.add(ny); out.add(nz);
    }

    private float[] bake() {
        var out=new it.unimi.dsi.fastutil.floats.FloatArrayList();
        if (mesh!=null) {
            for (int i=0;i<mesh.length;i+=18) {
                Vec3 a=new Vec3(mesh[i],mesh[i+1],mesh[i+2]);
                Vec3 n=new Vec3(mesh[i+6],mesh[i+7],mesh[i+8]).subtract(a)
                        .cross(new Vec3(mesh[i+12],mesh[i+13],mesh[i+14]).subtract(a)).normalize();
                for(int j=i;j<i+18;j+=6) vertex(out,mesh[j],mesh[j+1],mesh[j+2],mesh[j+3],mesh[j+4],
                        Float.floatToRawIntBits(mesh[j+5]),(float)n.x,(float)n.y,(float)n.z);
            }
        } else {
            var mgr=Minecraft.getInstance().getModelManager();
            var baked=mgr.getModel(ModelResourceLocation.standalone(model));
            if (baked==mgr.getMissingModel() || baked.isCustomRenderer()) throw new IllegalArgumentException(model.toString());
            var rng=RandomSource.create();
            int[] corners={0,1,2,0,2,3};
            Direction[] sides=Direction.values();
            for(int face=0;face<=sides.length;face++) {
                rng.setSeed(42);
                for(var quad:baked.getQuads(null,face==sides.length ? null : sides[face],rng)) {
                    int[] v=quad.getVertices();
                    if (v.length!=32 || quad.isTinted()) throw new IllegalArgumentException("Unsupported quad in "+model);
                    var n=quad.getDirection();
                    for(int c:corners) {
                        int j=c*8;
                        int abgr=v[j+3];
                        int argb=(abgr&0xff00ff00)|((abgr&255)<<16)|((abgr>>16)&255);
                        vertex(out,Float.intBitsToFloat(v[j]),Float.intBitsToFloat(v[j+1]),Float.intBitsToFloat(v[j+2]),
                                Float.intBitsToFloat(v[j+4]),Float.intBitsToFloat(v[j+5]),argb,n.getStepX(),n.getStepY(),n.getStepZ());
                    }
                }
            }
        }
        if (out.isEmpty()) throw new IllegalArgumentException("Empty instance mesh");
        return out.toFloatArray();
    }

    private int loc(String name) { return glGetUniformLocation(program,name); }
    private void init() throws IOException {
        LIVE.add(this);
        float[] baked=bake();
        vertices=baked.length/12;
        program=PassState.sources(source(".vsh"),source(".fsh"),ATTR);
        glUseProgram(program);
        vp=loc("ViewProjection"); offset=loc("Origin"); time=loc("uTime");
        textured=loc("Textured"); fogRange=loc("FogRange"); fogColor=loc("FogColor");
        glUniform1i(loc("Atlas"),0); glUniform1i(loc("Lightmap"),1); glUniform1i(loc("Animation"),2);
        vao=glGenVertexArrays(); glBindVertexArray(vao);
        geometry=glGenBuffers(); glBindBuffer(GL_ARRAY_BUFFER,geometry);
        glBufferData(GL_ARRAY_BUFFER,baked,GL_STATIC_DRAW);
        int[] layout={3,2,4,3};
        for (int i=0,j=0;i<4;j+=layout[i++]) {
            glEnableVertexAttribArray(i);
            glVertexAttribPointer(i,layout[i],GL_FLOAT,false,48,j*4L);
        }
        rows=glGenBuffers(); glBindBuffer(GL_ARRAY_BUFFER,rows);
        for(int i=0;i<6+slots;i++) {
            glEnableVertexAttribArray(4+i);
            glVertexAttribPointer(4+i,4,GL_FLOAT,false,stride*4,i*16L);
            glVertexAttribDivisor(4+i,1);
        }
    }

    private void upload(float[] data,BitSet dirty,int count) {
        if (capacity>=count && dirty.isEmpty()) return;
        glBindBuffer(GL_ARRAY_BUFFER,rows);
        if (capacity<count) {
            staging=org.lwjgl.BufferUtils.createFloatBuffer(data.length);
            glBufferData(GL_ARRAY_BUFFER,4L*data.length,GL_DYNAMIC_DRAW);
            capacity=data.length/stride;
            dirty.set(0,count);
        }
        if (dirty.cardinality()>count/2) dirty.set(0,count);
        for(int i=dirty.nextSetBit(0);i>=0;) {
            int end=dirty.nextClearBit(i);
            staging.clear().put(data,i*stride,(end-i)*stride).flip();
            glBufferSubData(GL_ARRAY_BUFFER,4L*i*stride,staging);
            i=dirty.nextSetBit(end);
        }
        dirty.clear();
    }

    public boolean draw(Vec3 camera,Vec3 base,Matrix4fc projection,float seconds,float[] data,BitSet dirty,int count) {
        if (failed || !RenderSystem.isOnRenderThread() || !RenderMode.custom() || RenderMode.shaderPack()
                || Minecraft.useShaderTransparency() || ZoomPass.active() || !GL.getCapabilities().OpenGL33) return false;
        int previousLight=RenderSystem.getShaderTexture(2);
        try (var state=new PassState(3,false)) {
            try {
                if (previousLight<=0) Minecraft.getInstance().gameRenderer.lightTexture().turnOnLightLayer();
                int light=RenderSystem.getShaderTexture(2);
                if (light<=0) return false;
                int tex=texture==null ? 0 : Minecraft.getInstance().getTextureManager().getTexture(texture).getId();
                int vat=animation==null ? 0 : Minecraft.getInstance().getTextureManager().getTexture(animation).getId();
                if (program==0) init();
                glBindVertexArray(vao);
                upload(data,dirty,count);
                glUseProgram(program);
                glEnable(GL_DEPTH_TEST); glDepthMask(true); glDepthFunc(GL_LEQUAL);
                glDisable(GL_BLEND); glDisable(GL_CULL_FACE);
                glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D,tex);
                glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D,light);
                glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D,vat);
                glUniform1i(textured,texture==null ? 0 : 1);
                (projection==null ? RenderFrame.viewProjection : projection).get(matrix);
                glUniformMatrix4fv(vp,false,matrix);
                glUniform3f(offset,(float)(base.x-camera.x),(float)(base.y-camera.y),(float)(base.z-camera.z));
                glUniform1f(time,seconds);
                glUniform2f(fogRange,RenderSystem.getShaderFogStart(),RenderSystem.getShaderFogEnd());
                glUniform4fv(fogColor,RenderSystem.getShaderFogColor());
                glDrawArraysInstanced(GL_TRIANGLES,0,vertices,count);
                return true;
            } finally {
                if (previousLight<=0) {
                    Minecraft.getInstance().gameRenderer.lightTexture().turnOffLightLayer();
                    RenderSystem.setShaderTexture(2,previousLight);
                }
                state.restoreRenderSystem();
            }
        } catch (IOException|RuntimeException e) {
            release();
            failed=true;
            LIVE.add(this);
            com.mojang.logging.LogUtils.getLogger().warn("Instance batch {} / {} disabled until reload",model,shader,e);
            return false;
        }
    }

    private void release() {
        if (program!=0) glDeleteProgram(program);
        if (geometry!=0) glDeleteBuffers(geometry);
        if (rows!=0) glDeleteBuffers(rows);
        if (vao!=0) glDeleteVertexArrays(vao);
        staging=null;
        vao=geometry=rows=program=capacity=0;
        failed=false;
        LIVE.remove(this);
    }
    static void reload() { for (var p:List.copyOf(LIVE)) p.release(); }
    @Override public void close() {
        if (RenderSystem.isOnRenderThread()) release();
        else RenderSystem.recordRenderCall(this::release);
    }
}
