package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.asset.GlbBloom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import static org.lwjgl.opengl.GL32C.*;

/** Main-view inputs shared by persistent, immediate and HUD shaders. Render thread only. */
final class RenderFrame {
    static final String SCENE="SceneSampler", DEPTH="DepthSampler";
    private static final Matrix4f projection=new Matrix4f(), invProj=new Matrix4f(), invView=new Matrix4f();
    private static final Vector3f sun=new Vector3f(0,1,0);
    private static Vec3 camera=Vec3.ZERO;
    private static final SceneSnapshot snapshot=new SceneSnapshot();
    private static boolean enabled,failed;

    private RenderFrame() {}

    static void begin(RenderLevelStageEvent event) {
        var mc=Minecraft.getInstance();
        enabled=RenderMode.custom() && mc.level!=null;
        long now=System.nanoTime();
        snapshot.begin(enabled,now);
        TerrainViews.begin(enabled,now);
        GlbBloom.begin(enabled);
        projection.set(event.getProjectionMatrix()).invert(invProj);
        // AFTER_SKY precedes LevelRenderer's push of the camera rotation onto RenderSystem.
        // The event already carries the view used to draw the world, including third person.
        event.getModelViewMatrix().invert(invView);
        camera=event.getCamera().getPosition();
        if(mc.level!=null) {
            float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
            double t=mc.level.getTimeOfDay(partial)*Math.PI*2;
            sun.set((float)-Math.sin(t),(float)Math.cos(t),0);
        }

    }

    static int shadow(boolean fast) {
        return enabled && mainBound()?TerrainViews.sun(camera,sun,fast):0;
    }

    static int view(float[] origin,float[] params,boolean fast) {
        Vec3 eye=origin!=null && origin.length==3?new Vec3(origin[0],origin[1],origin[2]):camera;
        var current=Minecraft.getInstance().gameRenderer.getMainCamera();
        boolean relative=Math.abs(params[3])>=1;
        float yaw=params[0]+(relative?current.getYRot():0);
        float pitch=params[1]+(relative?current.getXRot():0);
        return enabled && mainBound()?TerrainViews.view(eye,yaw,pitch,params[2]>0?params[2]:60,fast):0;
    }

    static long bytes() { return snapshot.bytes(); }

    static int depthTexture() { return snapshot.depth(); }

    static void invalidate() { snapshot.invalidate(); }
    static void colorChanged() { snapshot.invalidateColor(); }

    static void finishParticles() {
        if(GlbBloom.pending()) {
            RenderProfile.begin(RenderTimers.Stage.BLOOM);
            try { GlbBloom.finish(enabled && mainBound()); }
            finally { RenderProfile.end(RenderTimers.Stage.BLOOM); }
        } else GlbBloom.finish(false);
        // Early world passes may have sampled before terrain/entities were finished.
        snapshot.invalidate();
    }

    private static boolean mainBound() {
        var main=Minecraft.getInstance().getMainRenderTarget();
        return SceneSnapshot.compatible(main.frameBufferId,main.width,main.height);
    }

    static boolean bind(ShaderInstance shader,boolean color,boolean depth) {
        int mask=(color?GL_COLOR_BUFFER_BIT:0)|(depth?GL_DEPTH_BUFFER_BIT:0);
        if(mask!=0) {
            if(!enabled || failed || !mainBound() || !copy(mask)) return false;
            if(color) shader.setSampler(SCENE,snapshot.color());
            if(depth) shader.setSampler(DEPTH,snapshot.depth());
        }
        shader.safeGetUniform("CameraPos").set((float)camera.x,(float)camera.y,(float)camera.z);
        shader.safeGetUniform("SunDir").set(sun.x,sun.y,sun.z);
        shader.safeGetUniform("SceneProjMat").set(projection);
        shader.safeGetUniform("InvProjMat").set(invProj);
        shader.safeGetUniform("InvViewMat").set(invView);
        return true;
    }

    private static boolean copy(int requested) {
        var main=Minecraft.getInstance().getMainRenderTarget();
        try {
            return snapshot.copy(main.frameBufferId,main.width,main.height,main.getDepthTextureId(),requested);
        } catch(RuntimeException ex) {
            failed=true;
            snapshot.close();
            com.mojang.logging.LogUtils.getLogger().warn("Scene effects disabled until resource reload",ex);
            return false;
        }
    }

    static void release() {
        enabled=failed=false;
        snapshot.close();
        RenderProfile.release();
        GlbBloom.release();
        WorldPass.release();
        TerrainViews.release();
    }
}
