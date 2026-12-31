package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryUtil;
import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.IdentityHashMap;
import static org.lwjgl.opengl.GL43C.*;

/** Shared render-thread dispatch storage. Only unblended local key samples live on the CPU. */
final class GlbCompute implements AutoCloseable {
    private static int users,program,buffer;
    private static boolean failed;
    private static FloatBuffer staging;
    private final Long2ObjectLinkedOpenHashMap<float[]> tracks=new Long2ObjectLinkedOpenHashMap<>();
    // Many independently aimed copies share the same source clips within a dispatch.
    private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap starts=new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private float[] layout;
    private boolean acquired;

    static boolean enabled() {
        return !failed && GL.getCapabilities().OpenGL43 && GdynClientConfig.glbCompute();
    }

    private static void init() throws IOException {
        if (program!=0) return;
        String source;
        try (var in=GlbCompute.class.getResourceAsStream("/assets/gdynworld/shaders/core/glb_pose.comp")) {
            if (in==null) throw new IOException("Missing glb_pose.comp");
            source=new String(in.readAllBytes(),StandardCharsets.UTF_8);
        }
        int shader=glCreateShader(GL_COMPUTE_SHADER), id=glCreateProgram();
        try {
            glShaderSource(shader,source);
            glCompileShader(shader);
            if (glGetShaderi(shader,GL_COMPILE_STATUS)==0) throw new IOException(glGetShaderInfoLog(shader));
            glAttachShader(id,shader);
            glLinkProgram(id);
            if (glGetProgrami(id,GL_LINK_STATUS)==0) throw new IOException(glGetProgramInfoLog(id));
            buffer=glGenBuffers();
            if (buffer==0) throw new IOException("No GLB pose buffer");
            program=id;
        } finally {
            glDeleteShader(shader);
            if (program!=id) glDeleteProgram(id);
        }
    }

    private void layout(GlbModel mesh,IdentityHashMap<Object,Integer> offsets,int outputs) {
        var nodes=mesh.ordered();
        layout=new float[nodes.length*24+20*outputs];
        for (var n:nodes) {
            int i=n.slot*24;
            layout[i]=n.parent==null?-1:n.parent.slot;
            layout[i+1]=n.fixed?1:0;
            layout[i+4]=n.rotation.x; layout[i+5]=n.rotation.y;
            layout[i+6]=n.rotation.z; layout[i+7]=n.rotation.w;
            if (n.fixed) n.local.get(layout,i+8);
        }
        var identity=new Matrix4f();
        offsets.forEach((key,offset)->{
            int i=nodes.length*24+offset*20;
            if (key instanceof GlbModel.Node n) {
                layout[i]=n.slot;
                identity.get(layout,i+4);
            } else {
                var skin=(GlbModel.Skin)key;
                for (int j=0;j<skin.joints().length;j++,i+=20) {
                    layout[i]=mesh.joint(skin.joints()[j]).slot;
                    skin.inverse()[j].get(layout,i+4);
                }
            }
        });
    }

    private int track(GlbModel mesh,long key) {
        int pos=starts.get(key);
        if (pos!=0) return pos;
        pos=staging.position()/4;
        starts.put(key,pos);
        float[] values=tracks.getAndMoveToLast(key);
        if (values==null) {
            values=tracks.size()>=24?tracks.removeFirst():new float[mesh.ordered().length*12];
            mesh.localTrack(key,values);
            tracks.put(key,values);
        }
        staging.put(values);
        return pos;
    }

    boolean dispatch(GlbModel mesh,IdentityHashMap<Object,Integer> offsets,int outputs,int texture,
                     GlbModel.InstanceFrame[] jobs,int[] rows,int count) {
        int n=mesh.ordered().length;
        if (n>256 || !enabled()) return false;
        try {
            if (!acquired) { users++; acquired=true; }
            init();
            if (layout==null) layout(mesh,offsets,outputs);
            int size=layout.length+8*count;
            for (int i=0;i<count;i++) {
                var job=jobs[i];
                size+=n*(job.mix()>0?24:12)+8*job.rotations().size();
            }
            if (size>4*1024*1024) return false;
            if (staging==null || staging.capacity()<size) {
                var next=MemoryUtil.memAllocFloat(Integer.highestOneBit(size-1)*2);
                if (staging!=null) MemoryUtil.memFree(staging);
                staging=next;
            }
            staging.clear().put(layout);
            starts.clear();
            staging.position(layout.length+count*8);
            for (int i=0;i<count;i++) {
                var job=jobs[i];
                int j=layout.length+8*i;
                int first=track(mesh,job.from()),second=0;
                if (job.mix()>0) {
                    if (job.source()==null) second=track(mesh,job.to());
                    else {
                        second=staging.position()/4;
                        for (int k=0;k<n;k++) {
                            int b=k*10;
                            staging.put(job.source(),b,3).put(0).put(job.source(),b+3,3).put(0).put(job.source(),b+6,4);
                        }
                    }
                }
                staging.put(j,first).put(j+1,second).put(j+2,staging.position()/4).put(j+3,0);
                staging.put(j+4,rows[i]).put(j+5,job.rotations().size()).put(j+6,job.mix()).put(j+7,0);
                for (var edit:job.rotations()) {
                    staging.put(edit.slot()).put(edit.rest()?1:0).put(edit.weight()).put(0);
                    staging.put(edit.x()).put(edit.y()).put(edit.z()).put(0);
                }
            }
            staging.flip();
            return submit(n,outputs,texture,count);
        } catch (IOException | RuntimeException | LinkageError e) {
            failed=true;
            com.mojang.logging.LogUtils.getLogger().warn("GLB compute unavailable, using CPU palettes",e);
            return false;
        }
    }

    private static boolean submit(int n,int outputs,int texture,int count) {
        int old=glGetInteger(GL_CURRENT_PROGRAM), generic=glGetInteger(GL_SHADER_STORAGE_BUFFER_BINDING);
        int indexed=glGetIntegeri(GL_SHADER_STORAGE_BUFFER_BINDING,0);
        long start=glGetInteger64i(GL_SHADER_STORAGE_BUFFER_START,0), bytes=glGetInteger64i(GL_SHADER_STORAGE_BUFFER_SIZE,0);
        int image=glGetIntegeri(GL_IMAGE_BINDING_NAME,0);
        int level=glGetIntegeri(GL_IMAGE_BINDING_LEVEL,0), layer=glGetIntegeri(GL_IMAGE_BINDING_LAYER,0);
        int access=glGetIntegeri(GL_IMAGE_BINDING_ACCESS,0), format=glGetIntegeri(GL_IMAGE_BINDING_FORMAT,0);
        boolean layered=glGetIntegeri(GL_IMAGE_BINDING_LAYERED,0)!=0;
        try {
            glBindBuffer(GL_SHADER_STORAGE_BUFFER,buffer);
            glBufferData(GL_SHADER_STORAGE_BUFFER,staging,GL_STREAM_DRAW);
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER,0,buffer);
            glBindImageTexture(0,texture,0,false,0,GL_WRITE_ONLY,GL_RGBA32F);
            glUseProgram(program);
            glUniform1i(0,n);
            glUniform1i(1,outputs);
            glDispatchCompute(count,1,1);
            glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT|GL_SHADER_IMAGE_ACCESS_BARRIER_BIT|GL_TEXTURE_UPDATE_BARRIER_BIT);
            return true;
        } finally {
            glUseProgram(old);
            glBindImageTexture(0,image,level,layered,layer,image==0?GL_READ_ONLY:access,image==0?GL_RGBA32F:format);
            if (indexed!=0 && bytes>0) glBindBufferRange(GL_SHADER_STORAGE_BUFFER,0,indexed,start,bytes);
            else glBindBufferBase(GL_SHADER_STORAGE_BUFFER,0,indexed);
            glBindBuffer(GL_SHADER_STORAGE_BUFFER,generic);
        }
    }

    @Override public void close() {
        tracks.clear();
        layout=null;
        if (!acquired) return;
        acquired=false;
        if (--users==0) {
            if (program!=0) glDeleteProgram(program);
            if (buffer!=0) glDeleteBuffers(buffer);
            if (staging!=null) MemoryUtil.memFree(staging);
            program=buffer=0;
            staging=null;
            failed=false;
        }
    }
}
