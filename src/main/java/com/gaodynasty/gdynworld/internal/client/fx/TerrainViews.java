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
final class TerrainViews {
    private static final Target shadow=new Target(), camera=new Target();
    private static final Matrix4f sunMatrix=new Matrix4f();
    private static int program;
    private static boolean failed;
    private static final class Vanilla {
        static final boolean replaced=ModList.get().isLoaded("sodium") || ModList.get().isLoaded("embeddium")
                || ModList.get().isLoaded("rubidium");
        static final RenderType[] layers={RenderType.solid(),RenderType.cutoutMipped(),RenderType.cutout()};
    }

    private static final class Target {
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
    }

    static int sun(Vec3 eye,Vector3f sun,boolean fast) {
        if(sun.y<.10f || !Minecraft.getInstance().level.dimensionType().hasSkyLight()) return 0;
        int size=fast?512:1024;
        // Snap the orthographic grid in light space to avoid shimmer on camera motion.
        var rotation=new Matrix4f().lookAt(0,0,0,-sun.x,-sun.y,-sun.z,0,0,1);
        double texel=48.0/size;
        double x=eye.x*rotation.m00()+eye.y*rotation.m10()+eye.z*rotation.m20();
        double y=eye.x*rotation.m01()+eye.y*rotation.m11()+eye.z*rotation.m21();
        sunMatrix.setOrtho(-24,24,-24,24,-48,48)
                .translate((float)(x-Math.rint(x/texel)*texel),(float)(y-Math.rint(y/texel)*texel),0).mul(rotation);
        return draw(shadow,eye,sunMatrix,size,sun)?shadow.depth:0;
    }

    static Matrix4f lightMatrix() { return sunMatrix; }

    static int view(Vec3 origin,float yaw,float pitch,float fov,boolean fast) {
        if(!Double.isFinite(origin.lengthSqr()) || !Float.isFinite(yaw+pitch+fov)) return 0;
        return draw(camera,origin,cameraMatrix(yaw,pitch,fov),fast?256:512,null)?camera.color:0;
    }

    static Matrix4f cameraMatrix(float yaw,float pitch,float fov) {
        return new Matrix4f().perspective((float)Math.toRadians(Math.clamp(fov,5,120)),1,.05f,80)
                .rotateX((float)Math.toRadians(Math.clamp(pitch,-90,90)))
                .rotateY((float)Math.toRadians(yaw+180));

    }

    private static boolean draw(Target target,Vec3 origin,Matrix4f matrix,int size,Vector3f sun) {
        var mc=Minecraft.getInstance();
        if(failed || Vanilla.replaced || !RenderMode.custom() || mc.level==null ||
                !((Object)mc.levelRenderer instanceof WorldPass.TerrainSource source)) return false;
        ViewArea area=source.gdynworld$area();
        if(area==null || area.sections==null) return false;
        long now=System.nanoTime();
        target.used=now;
        boolean cached=target.size==size && target.cache.reuse(area,now,origin.x,origin.y,origin.z,matrix,sun);
        RenderProfile.terrain(cached);
        if(cached) return true;
        int atlas=mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getId();
        try(var state=new PassState()) {
            if(program==0) program=PassState.program(VERTEX,FRAGMENT);
            target.bind(size,sun!=null);
            glUseProgram(program);
            glBindTexture(GL_TEXTURE_2D,atlas);
            glUniformMatrix4fv(glGetUniformLocation(program,"transform"),false,matrix.get(new float[16]));
            int offset=glGetUniformLocation(program,"offset");
            var frustum=new FrustumIntersection(matrix);
            for(var section:area.sections) {
                if(section==null) continue;
                var p=section.getOrigin();
                float x=(float)(p.getX()-origin.x),y=(float)(p.getY()-origin.y),z=(float)(p.getZ()-origin.z);
                if(!frustum.testAab(x,y,z,x+16,y+16,z+16)) continue;
                var compiled=section.getCompiled();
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
            target.cache.store(area,now,origin.x,origin.y,origin.z,matrix,sun);
            return true;
        } catch(RuntimeException error) {
            release();
            failed=true;
            com.mojang.logging.LogUtils.getLogger().warn("Terrain views disabled",error);
            return false;
        }
    }

    static long bytes() { return 4L*shadow.size*shadow.size+8L*camera.size*camera.size; }

    static void release() {
        shadow.close();
        camera.close();
        if(program!=0) glDeleteProgram(program);
        program=0;
        failed=false;
    }

    static final String VERTEX="""
        #version 150
        in vec3 Position;
        in vec4 Color;
        in vec2 UV0;
        uniform mat4 transform;
        uniform vec3 offset;
        out vec2 uv;
        out vec4 tint;
        void main() {
            gl_Position=transform*vec4(Position+offset,1);
            uv=UV0;
            tint=Color;
        }
        """;
    static final String FRAGMENT="""
        #version 150
        uniform sampler2D atlas;
        in vec2 uv;
        in vec4 tint;
        out vec4 result;
        void main() {
            vec4 c=texture(atlas,uv);
            if(c.a<0.5) discard;
            result=vec4(c.rgb*tint.rgb,1);
        }
        """;
}
