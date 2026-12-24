package com.gaodynasty.gdynworld.internal.client.fx;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.lwjgl.BufferUtils;
import java.nio.FloatBuffer;
import static org.lwjgl.opengl.GL32C.*;

/** Reusable quad stream for isolated camera and light passes. Coordinates are eye-relative. */
final class ViewMesh implements VertexConsumer, AutoCloseable {
    private static final int LIMIT=65536, STRIDE=9;
    private final FloatBuffer data=BufferUtils.createFloatBuffer(LIMIT*STRIDE);
    private final int[] textures=new int[256], ends=new int[256];
    private int vao,vbo,ebo,groups,base;
    private boolean full;
    private final int[] masks=new int[256], colors=new int[256], sorted=new int[256];
    private final boolean[] blended=new boolean[256];
    private final double[] depths=new double[256];

    private boolean uploaded;
    void reset() { groups=base=0; full=uploaded=false; data.clear(); }
    boolean emits() {
        for(int i=0;i<groups;i++) if(colors[i]!=0) return true;
        return false;
    }
    boolean empty() { return groups==0; }
    boolean full() { return full || groups==ends.length; }
    boolean fits(int vertices,int materials) {
        return !full && vertices>=0 && vertices<=data.remaining()/STRIDE
                && materials>=0 && materials<=ends.length-groups;
    }
    void rollback() { data.position(base); }

    void commit(int texture) { commit(texture,false,0,0,0); }

    void commit(int texture,boolean transparent,double distance,int mask,int color) {
        if(full() || (data.position()-base)%(4*STRIDE)!=0) { rollback(); return; }
        if(base==data.position()) return;
        int last=groups-1;
        if(last<0 || transparent || blended[last] || textures[last]!=texture || masks[last]!=mask || colors[last]!=color) {
            textures[groups]=texture;
            masks[groups]=mask;
            colors[groups]=color;
            blended[groups]=transparent;
            depths[groups++]=distance;
        }
        base=data.position();
        ends[groups-1]=base/STRIDE/4*6;
    }

    @Override public VertexConsumer addVertex(float x,float y,float z) {
        if(data.remaining()<STRIDE) { full=true; return this; }
        data.put(x).put(y).put(z).put(1).put(1).put(1).put(1).put(0).put(0);
        return this;
    }
    @Override public VertexConsumer setColor(int r,int g,int b,int a) {
        if(!full) {
            int i=data.position()-6;
            data.put(i,r/255f).put(i+1,g/255f).put(i+2,b/255f).put(i+3,a/255f);
        }
        return this;
    }
    @Override public VertexConsumer setUv(float u,float v) {
        if(!full) data.put(data.position()-2,u).put(data.position()-1,v);
        return this;
    }
    @Override public VertexConsumer setUv1(int u,int v) { return this; }
    @Override public VertexConsumer setUv2(int u,int v) { return this; }
    @Override public VertexConsumer setNormal(float x,float y,float z) { return this; }

    private void init() {
        vao=glGenVertexArrays();
        vbo=glGenBuffers();
        ebo=glGenBuffers();
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER,vbo);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,ebo);
        var indices=BufferUtils.createShortBuffer(LIMIT/4*6);
        for(int i=0;i<LIMIT;i+=4) {
            indices.put((short)i).put((short)(i+1)).put((short)(i+2));
            indices.put((short)i).put((short)(i+2)).put((short)(i+3));
        }
        glBufferData(GL_ELEMENT_ARRAY_BUFFER,indices.flip(),GL_STATIC_DRAW);
        for(int i=0;i<3;i++) glEnableVertexAttribArray(i);
        glVertexAttribPointer(0,3,GL_FLOAT,false,STRIDE*4,0L);
        glVertexAttribPointer(1,4,GL_FLOAT,false,STRIDE*4,12L);
        glVertexAttribPointer(2,2,GL_FLOAT,false,STRIDE*4,28L);
    }

    void draw(int shader) {
        if(empty()) return;
        if(vao==0) init();
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER,vbo);
        if(!uploaded) glBufferData(GL_ARRAY_BUFFER,data.flip(),GL_STREAM_DRAW);
        uploaded=true;   // 几个视图共用一份时只传一次
        int tint=glGetUniformLocation(shader,"emission"), alpha=glGetUniformLocation(shader,"transparent");
        glUniform1i(glGetUniformLocation(shader,"glowMask"),1);
        int n=0;
        try {
            for(int i=0;i<groups;i++) {
                if(!blended[i]) { drawGroup(i,tint); continue; }
                int j=n++;
                while(j>0 && depths[sorted[j-1]]<depths[i]) {
                    sorted[j]=sorted[j-1];
                    j--;
                }
                sorted[j]=i;
            }
            if(n>0) {
                glEnable(GL_BLEND);
                glBlendEquation(GL_FUNC_ADD);
                glBlendFuncSeparate(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA,GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
                glDepthMask(false);
                glUniform1i(alpha,1);
                for(int i=0;i<n;i++) drawGroup(sorted[i],tint);
            }
        } finally {
            glUniform1i(alpha,0);
            glUniform3f(tint,0,0,0);
        }
    }

    private void drawGroup(int i,int tint) {
        int color=colors[i];
        if(color!=0) {
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D,masks[i]);
            glActiveTexture(GL_TEXTURE0);
        }
        glUniform3f(tint,((color>>>16)&255)/255f,((color>>>8)&255)/255f,(color&255)/255f);
        int first=i==0?0:ends[i-1];
        glBindTexture(GL_TEXTURE_2D,textures[i]);
        glDrawElements(GL_TRIANGLES,ends[i]-first,GL_UNSIGNED_SHORT,first*2L);
        RenderProfile.draw();
    }

    @Override public void close() {
        glDeleteVertexArrays(vao);
        glDeleteBuffers(vbo);
        glDeleteBuffers(ebo);
        vao=vbo=ebo=0;
    }
}
