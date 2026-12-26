package com.gaodynasty.gdynworld.internal.client.fx.terrain;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.fx.WorldView;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL;
import static org.lwjgl.opengl.GL43C.*;

/** Farthest depth at 8, 16, 32 and 64 pixel scales. Opaque terrain only.
 * The CPU consumes only completed jobs. A missed sample always leaves the ordinary culler in control. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class DepthHierarchy {
    private static final String SOURCE = """
        #version 430 core
        layout(local_size_x=8,local_size_y=8) in;
        layout(binding=0) uniform sampler2D scene;
        layout(std430,binding=0) buffer Levels { float z[]; };
        layout(location=0) uniform ivec4 src;
        layout(location=1) uniform ivec3 dst;
        void main(){
            ivec2 id=ivec2(gl_GlobalInvocationID.xy);
            if(any(greaterThanEqual(id,dst.xy))) return;
            float farZ=0.0;
            for(int y=0;y<src.w;y++) for(int x=0;x<src.w;x++){
                ivec2 p=id*src.w+ivec2(x,y);
                if(any(greaterThanEqual(p,src.xy))) {farZ=1.0;continue;}
                float v=src.w==8 ? texelFetch(scene,p,0).r : z[src.z+p.y*src.x+p.x];
                farZ=max(farZ,v);
            }
            z[dst.z+id.y*dst.x+id.x]=farZ;
        }
        """;
    private static final int[] width = new int[4], height = new int[4], offset = new int[4];
    private static final Matrix4f queued = new Matrix4f(), view = new Matrix4f();
    private static final Vector4f point = new Vector4f();
    private static Vec3 origin, queuedEye;
    private static long fence, issued, validUntil;
    private static int program, buffer, w, h, revision, queuedRevision;
    private static float[] data;
    private static boolean failed;
    private DepthHierarchy() {}

    public static void invalidate() { revision++; origin = null; }

    private static int compile() {
        int shader = glCreateShader(GL_COMPUTE_SHADER);
        try {
            glShaderSource(shader,SOURCE);
            glCompileShader(shader);
            if (glGetShaderi(shader,GL_COMPILE_STATUS)==0) throw new IllegalStateException(glGetShaderInfoLog(shader));
            int result = glCreateProgram();
            glAttachShader(result,shader);
            glLinkProgram(result);
            if (glGetProgrami(result,GL_LINK_STATUS)!=0) return result;
            String message = glGetProgramInfoLog(result);
            glDeleteProgram(result);
            throw new IllegalStateException(message);
        } finally { glDeleteShader(shader); }
    }

    private static void release() {
        if (fence != 0) glDeleteSync(fence);
        if (buffer != 0) glDeleteBuffers(buffer);
        if (program != 0) glDeleteProgram(program);
        origin = queuedEye = null;
        data = null;
        fence = 0;
        buffer = program = w = h = 0;
    }

    @SubscribeEvent static void quit(GameShuttingDownEvent event) { release(); }

    @SubscribeEvent static void capture(RenderLevelStageEvent event) {
        if (event.getStage()!=RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS || WorldView.drawing()
                || RenderMode.shadowPass() || failed) return;
        if (!Regions.on() || !GdynClientConfig.depthCull() || !GdynClientConfig.cullHidden()
                || RenderMode.shaderPack() || !GL.getCapabilities().OpenGL43) {
            if (program != 0) release();
            return;
        }
        var target = Minecraft.getInstance().getMainRenderTarget();
        int depth = target.getDepthTextureId();
        if (depth <= 0 || target.width <= 0 || target.height <= 0
                || target.width != target.viewWidth || target.height != target.viewHeight
                || glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING) != target.frameBufferId) {
            invalidate();
            return;
        }
        try {
            if (program == 0) program = compile();
            update(event, depth, target.width, target.height);
        } catch (RuntimeException error) {
            failed = true;
            release();
            com.mojang.logging.LogUtils.getLogger().warn("Disabling hierarchical depth culling",error);
        }
    }

    private static void update(RenderLevelStageEvent event, int depth, int x, int y) {
        long now = System.nanoTime();
        if (fence != 0) {
            int status = glClientWaitSync(fence,0,0);
            if (status == GL_TIMEOUT_EXPIRED) return;
            glDeleteSync(fence);
            fence = 0;
            if (status == GL_WAIT_FAILED) throw new IllegalStateException("Depth buffer fence failed");
            if (w == x && h == y && queuedRevision == revision && now-issued < 80_000_000L
                    && queuedEye.distanceToSqr(event.getCamera().getPosition()) <= 1e-6) {
                int old = glGetInteger(GL_COPY_READ_BUFFER_BINDING);
                glBindBuffer(GL_COPY_READ_BUFFER,buffer);
                try { glGetBufferSubData(GL_COPY_READ_BUFFER,0L,data); }
                finally { glBindBuffer(GL_COPY_READ_BUFFER,old); }
                view.set(queued);
                origin = queuedEye;
                validUntil = issued+80_000_000L;
            }
        }
        if (x != w || y != h) origin = null;
        if (now-issued < 15_000_000L && w == x && h == y) return;
        if (buffer == 0) buffer = glGenBuffers();
        int active = glGetInteger(GL_ACTIVE_TEXTURE), priorProgram = glGetInteger(GL_CURRENT_PROGRAM);
        int storage = glGetInteger(GL_SHADER_STORAGE_BUFFER_BINDING);
        int indexed = glGetIntegeri(GL_SHADER_STORAGE_BUFFER_BINDING,0);
        long start = glGetInteger64i(GL_SHADER_STORAGE_BUFFER_START,0);
        long bytes = glGetInteger64i(GL_SHADER_STORAGE_BUFFER_SIZE,0);
        glActiveTexture(GL_TEXTURE0);
        int tex = glGetInteger(GL_TEXTURE_BINDING_2D), sampler = glGetInteger(GL_SAMPLER_BINDING);
        try {
            if (w != x || h != y) {
                w = x; h = y;
                int count = 0;
                for (int i=0;i<4;i++) {
                    int step = 8 << i;
                    width[i]=(w+step-1)/step;
                    height[i]=(h+step-1)/step;
                    offset[i]=count;
                    count+=width[i]*height[i];
                }
                data=new float[count];
                glBindBuffer(GL_SHADER_STORAGE_BUFFER,buffer);
                glBufferData(GL_SHADER_STORAGE_BUFFER,count*4L,GL_STREAM_READ);
            }
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER,0,buffer);
            glBindTexture(GL_TEXTURE_2D,depth);
            glBindSampler(0,0);
            glUseProgram(program);
            for (int i=0;i<4;i++) {
                if(i==0) glUniform4i(0,w,h,0,8);
                else glUniform4i(0,width[i-1],height[i-1],offset[i-1],2);
                glUniform3i(1,width[i],height[i],offset[i]);
                glDispatchCompute((width[i]+7)/8,(height[i]+7)/8,1);
                glMemoryBarrier(i==3 ? GL_BUFFER_UPDATE_BARRIER_BIT : GL_SHADER_STORAGE_BARRIER_BIT);
            }
            fence=glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE,0);
            if (fence == 0) throw new IllegalStateException("Missing depth fence");
            queued.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
            queuedEye=event.getCamera().getPosition();
            issued=now;
            queuedRevision=revision;
        } finally {
            glUseProgram(priorProgram);
            glBindSampler(0,sampler);
            glBindTexture(GL_TEXTURE_2D,tex);
            glActiveTexture(active);
            if (indexed != 0 && bytes > 0) glBindBufferRange(GL_SHADER_STORAGE_BUFFER,0,indexed,start,bytes);
            else glBindBufferBase(GL_SHADER_STORAGE_BUFFER,0,indexed);
            glBindBuffer(GL_SHADER_STORAGE_BUFFER,storage);
        }
    }

    static boolean available() { return origin != null; }

    static boolean hidden(Vec3 eye,AABB box) {
        if (origin==null || System.nanoTime()>=validUntil || WorldView.drawing() || RenderMode.shadowPass()
                || origin.distanceToSqr(eye) > 1e-6 || box.distanceToSqr(eye)<16) return false;
        float left=1, right=-1, bottom=1, top=-1, nearest=1;
        for(int i=0;i<8;i++) {
            point.set((float)(((i&1)==0?box.minX:box.maxX)-origin.x),
                    (float)(((i&2)==0?box.minY:box.maxY)-origin.y),
                    (float)(((i&4)==0?box.minZ:box.maxZ)-origin.z),1);
            view.transform(point);
            if (!(point.w > 0)) return false;
            float x=point.x/point.w, y=point.y/point.w, z=point.z/point.w;
            if (!(Math.abs(x)<1 && Math.abs(y)<1 && Math.abs(z)<1)) return false;
            left=Math.min(left,x); right=Math.max(right,x);
            bottom=Math.min(bottom,y); top=Math.max(top,y); nearest=Math.min(nearest,z);
        }
        int mip=0;
        while(mip<3 && Math.max((right-left)*w,(top-bottom)*h) > (64<<mip)) mip++;
        int shift=3+mip;
        int x0=((int)((left+1)*w*.5f)-1)>>shift, x1=((int)((right+1)*w*.5f)+1)>>shift;
        int y0=((int)((bottom+1)*h*.5f)-1)>>shift, y1=((int)((top+1)*h*.5f)+1)>>shift;
        if(x0<0 || y0<0 || x1>=width[mip] || y1>=height[mip] || (x1-x0+1)*(y1-y0+1)>64) return false;
        float limit=nearest*.5f+.5f-0.00002f;
        for(int y=y0;y<=y1;y++) for(int x=x0;x<=x1;x++)
            if(!(data[offset[mip]+y*width[mip]+x]<limit)) return false;
        return true;
    }
}
