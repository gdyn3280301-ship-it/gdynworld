package com.gaodynasty.gdynworld.internal.client.asset;

import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import static org.lwjgl.opengl.GL32C.*;

/**
 * One lazy RGBA32F atlas per resolved mesh. Each row contains a complete pose,
 * including rigid accessories. Matrix references follow GlbModel.updateMatrices().
 * Rows are LRU: a batch touches at most 256 distinct rows, so none of its rows
 * can be evicted before drawing. All methods are render-thread only.
 */
final class GlbFrames implements AutoCloseable {
    private static final int ROWS=256;
    private static final long BUDGET=64L<<20;
    private static long allocated;
    private final IdentityHashMap<Object,Integer> offsets=new IdentityHashMap<>();
    private final ArrayList<Matrix4f> matrices=new ArrayList<>();
    private final Object2IntLinkedOpenHashMap<GlbModel.InstanceFrame> cache=new Object2IntLinkedOpenHashMap<>();
    private final int[] rows=new int[ROWS], destinations=new int[ROWS];
    private final GlbModel.InstanceFrame[] jobs=new GlbModel.InstanceFrame[ROWS];
    private final GlbCompute compute=new GlbCompute();
    private boolean computeMode;
    private final boolean[] computed=new boolean[ROWS];
    boolean computed(int i) { return computed[rows[i]]; }
    private FloatBuffer data;
    private int texture,bytes;
    private boolean unsupported;

    GlbFrames(List<GlbModel.Part> parts) {
        cache.defaultReturnValue(-1);
        for (var part:parts) {
            Object key=key(part);
            if (offsets.containsKey(key)) continue;
            offsets.put(key,matrices.size());
            if (part.binding()==null) matrices.add(part.node().world);
            else java.util.Collections.addAll(matrices,part.binding().skin().palette());
        }
        bytes=matrices.size()*64*ROWS;
        unsupported=matrices.isEmpty() || matrices.size()>512 || matrices.size()*4>glGetInteger(GL_MAX_TEXTURE_SIZE)
                || glGetInteger(GL_MAX_VERTEX_TEXTURE_IMAGE_UNITS)<2;
    }

    private static Object key(GlbModel.Part part) {
        return part.binding()==null ? part.node() : part.binding().skin();
    }
    int offset(GlbModel.Part part) { return offsets.get(key(part)); }
    int texture() { return texture; }
    int row(int index) { return rows[index]; }

    boolean prepare(GlbModel model,GlbModel.InstanceFrame[] samples,int start,int count) {
        if (unsupported || (texture==0 && allocated+bytes>BUDGET)) return false;
        boolean mode=GlbCompute.enabled();
        if (mode!=computeMode) { cache.clear(); computeMode=mode; }
        int previous=-1,unpack=0,skipX=0,skipY=0,missing=0;
        try {
            for (int i=0;i<count;i++) {
                var frame=samples[start+i];
                if (i>0 && frame==samples[start+i-1]) { rows[i]=rows[i-1]; continue; }
                int row=cache.getAndMoveToLast(frame);
                if (row<0) {
                    if (previous<0) {
                        previous=glGetInteger(GL_TEXTURE_BINDING_2D);
                        unpack=glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
                        skipX=glGetInteger(GL_UNPACK_SKIP_PIXELS);
                        skipY=glGetInteger(GL_UNPACK_SKIP_ROWS);
                        if (unpack!=0) glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
                        if (skipX!=0) glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);
                        if (skipY!=0) glPixelStorei(GL_UNPACK_SKIP_ROWS,0);
                        if (texture==0) {
                            if (!allocate()) return false;
                        } else glBindTexture(GL_TEXTURE_2D,texture);
                    }
                    row=cache.size()==ROWS ? cache.removeFirstInt() : cache.size();
                    jobs[missing]=frame;
                    destinations[missing++]=row;
                    cache.put(frame,row);
                }
                rows[i]=row;
            }
            boolean onGpu=missing>0 && compute.dispatch(model,offsets,matrices.size(),texture,jobs,destinations,missing);
            for (int i=0;i<missing;i++) computed[destinations[i]]=onGpu;
            if (missing>0 && !onGpu) {
                for (int i=0;i<missing;i++) {
                    model.batchPose(jobs[i]);
                    for (int j=0;j<matrices.size();j++) matrices.get(j).get(j*16,data);
                    glTexSubImage2D(GL_TEXTURE_2D,0,0,destinations[i],matrices.size()*4,1,GL_RGBA,GL_FLOAT,data);
                }
            }
            return true;
        } finally {
            java.util.Arrays.fill(jobs,0,missing,null);
            if (previous>=0) {
                glBindTexture(GL_TEXTURE_2D,previous);
                if (unpack!=0) glBindBuffer(GL_PIXEL_UNPACK_BUFFER,unpack);
                if (skipX!=0) glPixelStorei(GL_UNPACK_SKIP_PIXELS,skipX);
                if (skipY!=0) glPixelStorei(GL_UNPACK_SKIP_ROWS,skipY);
            }
        }
    }

    private boolean allocate() {
        int id=glGenTextures();
        if (id==0) { unsupported=true; return false; }
        try {
            glBindTexture(GL_TEXTURE_2D,id);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA32F,matrices.size()*4,ROWS,0,GL_RGBA,GL_FLOAT,0L);
            if (glGetTexLevelParameteri(GL_TEXTURE_2D,0,GL_TEXTURE_WIDTH)!=matrices.size()*4) {
                unsupported=true;
                return false;
            }
            data=MemoryUtil.memAllocFloat(matrices.size()*16);
            allocated+=bytes;
            texture=id;
            return true;
        } finally { if (texture==0) glDeleteTextures(id); }
    }

    @Override public void close() {
        compute.close();
        if (texture!=0) {
            glDeleteTextures(texture);
            MemoryUtil.memFree(data);
            allocated-=bytes;
            texture=0;
            data=null;
        }
        cache.clear();
    }
}
