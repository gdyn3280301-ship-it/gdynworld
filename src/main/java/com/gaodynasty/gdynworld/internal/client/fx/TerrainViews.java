package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import static org.lwjgl.opengl.GL32C.*;

/** Read-only render of already compiled terrain, independent of the main section list. */
public final class TerrainViews {
    private static final Target shadow=new Target(), camera=new Target();
    private static final Matrix4f sunMatrix=new Matrix4f();
    private static final Target directional=new Target();
    private static final Matrix4f directionMatrix=new Matrix4f();
    private static final Vector3f direction=new Vector3f();
    private static float radius;
    private static int directionDepth;
    private static boolean requested;
    private static final Matrix4f secondaryMatrix = new Matrix4f();
    private static int secondaryDepth;
    private static int program;
    private static ViewActors actors;
    private static Vec3 bodyOrigin;
    private static boolean actorsFailed;
    private static boolean failed;
    /** 方块实体有没有副视图能画的模型（给 Sodium 接入层用）。 */
    public static boolean hasSheet(net.minecraft.world.level.block.entity.BlockEntity block) { return ViewActors.sheet(block) != null; }

    static final class Vanilla {
        static final boolean replaced=com.gaodynasty.gdynworld.internal.client.RenderMode.terrainBackend()
                != com.gaodynasty.gdynworld.internal.client.RenderMode.TerrainBackend.VANILLA;
        static final RenderType[] layers={RenderType.solid(),RenderType.cutoutMipped(),RenderType.cutout()};
    }

    static final class Target {
        final java.util.List<net.minecraft.world.level.block.entity.BlockEntity> blocks=new java.util.ArrayList<>();
        Target composite;
        final BloomTargets bloom=new BloomTargets(true);
        boolean bloomFailed;
        long bloomUsed;
        final ViewReuse cache=new ViewReuse();
        long used;
        int id,color,depth,size;
        void bind(int resolution,boolean depthOnly) {
            if(size!=resolution) {
                close();
                id=glGenFramebuffers();
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER,id);
                depth=PassState.texture(GL_DEPTH_COMPONENT24,resolution,resolution);
                PassState.attach(GL_DEPTH_ATTACHMENT,depth);
                if(depthOnly) {
                    glDrawBuffer(GL_NONE);
                    int read=glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
                    glBindFramebuffer(GL_READ_FRAMEBUFFER,id);
                    glReadBuffer(GL_NONE);
                    glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
                }
                else {
                    color=PassState.texture(GL_RGBA8,resolution,resolution);
                    PassState.attach(GL_COLOR_ATTACHMENT0,color);
                }
                PassState.check();
                size=resolution;
            } else glBindFramebuffer(GL_DRAW_FRAMEBUFFER,id);
            glViewport(0,0,size,size);
            glDepthMask(true);
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            glClearBufferfv(GL_DEPTH,0,new float[]{1});
            if(!depthOnly) glClearBufferfv(GL_COLOR,0,new float[]{.43f,.63f,.82f,1});
        }
        void close() {
            if(composite!=null) composite.close();
            composite=null;
            blocks.clear();
            if(bloom.bytes()!=0) bloom.release();
            bloomFailed=false;
            glDeleteFramebuffers(id);
            glDeleteTextures(color);
            glDeleteTextures(depth);
            id=color=depth=size=0;
            cache.clear();
        }
    }

    static void begin(boolean enabled,long now) {
        if(camera.id!=0 && (!enabled || now-camera.used>=2_000_000_000L)) camera.close();
        if(shadow.id!=0 && (!enabled || now-shadow.used>=2_000_000_000L)) shadow.close();
        requested=false;
        directionDepth=secondaryDepth=0;
        if(directional.id!=0 && (!enabled || now-directional.used>=2_000_000_000L)) directional.close();
        if(camera.id==0 && shadow.id==0 && directional.id==0 && actors!=null) { actors.close(); actors=null; }
    }

    static int sun(Vec3 eye,Vector3f sun,boolean fast) {
        if(sun.y<.10f || !Minecraft.getInstance().level.dimensionType().hasSkyLight()) return 0;
        int size=fast?512:1024;
        orthographic(sunMatrix,eye,sun,24,size);
        if(!draw(shadow,eye,sunMatrix,size,sun)) return 0;
        return dynamic(shadow,eye,sunMatrix,true,fast).depth;
    }

    // Keep the original sun convention, switching up axis near the two singular directions.
    static void orthographic(Matrix4f matrix,Vec3 eye,Vector3f dir,float extent,int size) {
        boolean pole=Math.abs(dir.z)>.999f;
        var rotation=new Matrix4f().lookAt(0,0,0,-dir.x,-dir.y,-dir.z,0,pole?1:0,pole?0:1);
        double texel=2.0*extent/size;
        // 对齐用附近的一点当原点：用世界原点的话，太阳每转一点点，离得远的地方网格就乱跳，影子一直抖
        double ex=eye.x-Math.rint(eye.x/64)*64, ey=eye.y-Math.rint(eye.y/64)*64, ez=eye.z-Math.rint(eye.z/64)*64;
        double x=ex*rotation.m00()+ey*rotation.m10()+ez*rotation.m20();
        double y=ex*rotation.m01()+ey*rotation.m11()+ez*rotation.m21();
        matrix.setOrtho(-extent,extent,-extent,extent,-2*extent,2*extent)
                .translate((float)(x-Math.rint(x/texel)*texel),(float)(y-Math.rint(y/texel)*texel),0).mul(rotation);
    }

    static boolean validDirection(float[] spec) {
        if (spec.length!=4 || !(spec[3]>=1 && spec[3]<=48)) return false;
        float length=spec[0]*spec[0]+spec[1]*spec[1]+spec[2]*spec[2];
        return Float.isFinite(length) && length>1e-10f;
    }

    static int directional(Vec3 eye,float[] spec,boolean fast) {
        int pressure=RenderProfile.budget.level();
        if (failed || pressure>=3 || !validDirection(spec)) return 0;
        float k=org.joml.Math.invsqrt(spec[0]*spec[0]+spec[1]*spec[1]+spec[2]*spec[2]);
        float x=spec[0]*k,y=spec[1]*k,z=spec[2]*k;
        if (requested) return radius==spec[3] && direction.distanceSquared(x,y,z)<1e-10f ? directionDepth : 0;
        requested=true;
        if (radius!=spec[3]) directional.cache.clear();
        radius=spec[3];
        direction.set(x,y,z);
        boolean reduced=fast || pressure>=1;
        int size=pressure==2 ? 256 : reduced ? 512 : 1024;
        RenderProfile.begin(RenderTimers.Stage.DIRECTIONAL);
        try {
            orthographic(directionMatrix,eye,direction,radius,size);
            if (draw(directional,eye,directionMatrix,size,direction))
                directionDepth=dynamic(directional,eye,directionMatrix,true,reduced).depth;
            return directionDepth;
        } finally { RenderProfile.end(RenderTimers.Stage.DIRECTIONAL); }
    }

    static Matrix4f directionMatrix() { return directionMatrix; }
    static Vector3f direction() { return direction; }
    static boolean available() { return !failed; }

    static Matrix4f lightMatrix() { return sunMatrix; }

    /** 内置的地形 / 模型视图程序（ViewPasses 画动态模型用）；建不出来返回 0。 */
    static int program() {
        if(failed) return 0;
        if(program==0) program=PassState.program("terrain_view","terrain_view");
        return program;
    }

    static boolean replaced() { return Vanilla.replaced; }

    static int view(Vec3 origin,float yaw,float pitch,float fov,boolean fast) {
        if(!Double.isFinite(origin.lengthSqr()) || !Float.isFinite(yaw+pitch+fov)) return 0;
        var matrix=cameraMatrix(yaw,pitch,fov);
        if(!draw(camera,origin,matrix,fast?256:512,null)) return 0;
        Target result = dynamic(camera,origin,matrix,false,fast);
        secondaryMatrix.set(matrix);
        secondaryDepth = result.depth;
        return result.color;
    }

    static int viewDepth() { return secondaryDepth; }
    static Matrix4f viewMatrix() { return secondaryMatrix; }

    static Matrix4f cameraMatrix(float yaw,float pitch,float fov) {
        return new Matrix4f().perspective((float)Math.toRadians(Math.clamp(fov,5,120)),1,.05f,80)
                .rotateX((float)Math.toRadians(Math.clamp(pitch,-90,90)))
                .rotateY((float)Math.toRadians(yaw+180));

    }

    private static boolean draw(Target target,Vec3 origin,Matrix4f matrix,int size,Vector3f sun) {
        var mc=Minecraft.getInstance();
        if(failed || !RenderMode.custom() || mc.level==null) return false;
        if(Vanilla.replaced) return drawThrough(target,origin,matrix,size,sun);
        if(!((Object)mc.levelRenderer instanceof WorldPass.TerrainSource source)) return false;
        ViewArea area=source.gdynworld$area();
        if(area==null || area.sections==null) return false;
        long now=System.nanoTime();
        target.used=now;
        boolean cached=target.size==size && target.cache.reuse(area,now,origin.x,origin.y,origin.z,matrix,sun);
        RenderProfile.terrain(cached);
        if(cached) return true;
        int atlas=mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getId();
        try(var state=new PassState()) {
            if(program==0) program=PassState.program("terrain_view","terrain_view");
            target.bind(size,sun!=null);
            glUseProgram(program);
            glBindTexture(GL_TEXTURE_2D,atlas);
            glUniformMatrix4fv(glGetUniformLocation(program,"transform"),false,matrix.get(new float[16]));
            final int offset=glGetUniformLocation(program,"offset");
            var frustum=new FrustumIntersection(matrix);
            target.blocks.clear();
            boolean batched=com.gaodynasty.gdynworld.internal.client.fx.terrain.Regions.on();
            if(batched) com.gaodynasty.gdynworld.internal.client.fx.terrain.Regions.begin();
            for(var section:area.sections) {
                if(section==null) continue;
                var p=section.getOrigin();
                float x=(float)(p.getX()-origin.x),y=(float)(p.getY()-origin.y),z=(float)(p.getZ()-origin.z);
                if(!frustum.testAab(x,y,z,x+16,y+16,z+16)) continue;
                var compiled=section.getCompiled();
                for(var block:compiled.getRenderableBlockEntities())
                    if(ViewActors.sheet(block)!=null) target.blocks.add(block);
                if(batched) { com.gaodynasty.gdynworld.internal.client.fx.terrain.Regions.add(section); continue; }
                for(var layer:Vanilla.layers) {
                    if(compiled.isEmpty(layer)) continue;
                    var buffer=section.getBuffer(layer);
                    if(buffer==null || buffer.isInvalid()) continue;
                    glUniform3f(offset,x,y,z);
                    buffer.bind();
                    buffer.draw();
                    RenderProfile.draw();
                }
            }
            if(batched) for(var layer:Vanilla.layers)
                com.gaodynasty.gdynworld.internal.client.fx.terrain.Regions.draw(layer,origin,sun,(x,y,z)->glUniform3f(offset,x,y,z));
            target.cache.store(area,now,origin.x,origin.y,origin.z,matrix,sun);
            return true;
        } catch(RuntimeException error) {
            release();
            failed=true;
            com.mojang.logging.LogUtils.getLogger().warn("Terrain views disabled",error);
            return false;
        }
    }

    /** 非原版地形后端：经地形接入层画（没有原版 ViewArea，不走复用缓存）。 */
    private static boolean drawThrough(Target target,Vec3 origin,Matrix4f matrix,int size,Vector3f sun) {
        var access=TerrainAccess.current();
        if(access.viewsUnavailable()!=null) return false;
        target.used=System.nanoTime();
        RenderProfile.terrain(false);
        try(var state=new PassState()) {
            target.bind(size,sun!=null);
            target.blocks.clear();
            access.drawOpaque(origin,matrix,sun,null,true,target.blocks);
            return true;
        } catch(RuntimeException error) {
            release();
            failed=true;
            com.mojang.logging.LogUtils.getLogger().warn("Terrain views disabled",error);
            return false;
        }
    }

    private static Target dynamic(Target terrain,Vec3 origin,Matrix4f transform,boolean sun,boolean fast) {
        if(actorsFailed) return terrain;
        try {
            if(actors==null) actors=new ViewActors();
            var stream=actors.collect(origin,new FrustumIntersection(transform),sun,fast,RenderFrame.partial,terrain.blocks);
            if(stream.empty() && !(sun && ViewBodies.any())) {
                if(terrain.composite!=null && System.nanoTime()-terrain.composite.used>=2_000_000_000L) {
                    terrain.composite.close();
                    terrain.composite=null;
                }
                return terrain;
            }
            bodyOrigin=sun?origin:null;
            return overlay(terrain,transform,sun,stream,program,!sun && stream.emits()
                    && com.gaodynasty.gdynworld.internal.config.GdynClientConfig.modelBloom());
        } catch(RuntimeException error) {
            actorsFailed=true;
            com.mojang.logging.LogUtils.getLogger().warn("Secondary model rendering disabled",error);
            return terrain;
        }
    }

    // Always restore the static color/depth before drawing moving objects, even on a terrain cache hit.
    static Target overlay(Target terrain,Matrix4f transform,boolean sun,ViewMesh stream,int shader,boolean glow) {
        try(var state=new PassState()) {
            if(terrain.composite==null) terrain.composite=new Target();
            var output=terrain.composite;
            int size=terrain.size;
            output.bind(size,sun);
            output.used=System.nanoTime();
            int read=glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
            try {
                glBindFramebuffer(GL_READ_FRAMEBUFFER,terrain.id);
                glBlitFramebuffer(0,0,size,size,0,0,size,size,
                        GL_DEPTH_BUFFER_BIT|(sun?0:GL_COLOR_BUFFER_BIT),GL_NEAREST);
                RenderProfile.blit();
            } finally { glBindFramebuffer(GL_READ_FRAMEBUFFER,read); }
            glUseProgram(shader);
            glUniformMatrix4fv(glGetUniformLocation(shader,"transform"),false,transform.get(new float[16]));
            glUniform3f(glGetUniformLocation(shader,"offset"),0,0,0);
            boolean capture=false;
            if(glow && !sun && !output.bloomFailed) {
                try {
                    output.bloom.prepare(size,size);
                    PassState.attach(GL_COLOR_ATTACHMENT1,output.bloom.emission());
                    glDrawBuffers(new int[]{GL_COLOR_ATTACHMENT0,GL_COLOR_ATTACHMENT1});
                    PassState.check();
                    output.bloomUsed=output.used;
                    capture=true;
                } catch(RuntimeException ex) {
                    glDrawBuffer(GL_COLOR_ATTACHMENT0);
                    PassState.attach(GL_COLOR_ATTACHMENT1,0);
                    output.bloom.release();
                    output.bloomFailed=true;
                    com.mojang.logging.LogUtils.getLogger().warn("Secondary bloom unavailable",ex);
                }
            } else if(output.bloom.bytes()!=0 && output.used-output.bloomUsed>2_000_000_000L) {
                output.bloom.release();
            }
            try {
                stream.draw(shader);
                if(bodyOrigin!=null) ViewBodies.draw(shader,transform,bodyOrigin);
            }
            finally {
                if(capture) {
                    glDrawBuffer(GL_COLOR_ATTACHMENT0);
                    PassState.attach(GL_COLOR_ATTACHMENT1,0);
                }
            }
            if(capture) output.bloom.composite(output.id,output.depth);
            return output;
        }
    }

    static long bytes() {
        return (shadow.composite==null?4L:8L)*shadow.size*shadow.size
                +(directional.composite==null?4L:8L)*directional.size*directional.size
                +(camera.composite==null?8L:16L)*camera.size*camera.size
                +(camera.composite==null?0:camera.composite.bloom.bytes());
    }

    static void release() {
        if(actors!=null) actors.close();
        actors=null;
        actorsFailed=false;
        shadow.close();
        directional.close();
        directionDepth=secondaryDepth=0;
        camera.close();
        if(program!=0) glDeleteProgram(program);
        program=0;
        failed=false;
    }
}
