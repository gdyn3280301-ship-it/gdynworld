package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.SceneFrame;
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
    static final Matrix4f viewProjection = new Matrix4f();
    private static final Vector3f sun=new Vector3f(0,1,0);
    static float partial;
    private static Vec3 camera=Vec3.ZERO;
    private static final SceneSnapshot snapshot=new SceneSnapshot();
    static final PostTargets targets = new PostTargets();
    private static boolean enabled,failed,hdr,postGroup;
    /** HUD 屏幕通道正在画、并且光影包接管了世界：只许只读拷一份最终画面颜色给 SceneSampler。 */
    private static boolean hudScene;
    private static long hudUsed;
    private static final Matrix4f viewRotation = new Matrix4f();
    private static Vec3 secondaryOrigin=Vec3.ZERO;
    private static float day,rain,thunder;
    private static SceneFrame published;
    static final FrameHistory history=new FrameHistory();

    private RenderFrame() {}

    static void begin(RenderLevelStageEvent event) {
        var mc=Minecraft.getInstance();
        published=null;
        hdr=WorldPass.hdr();
        enabled=RenderMode.custom() && mc.level!=null;
        long now=System.nanoTime();
        snapshot.begin(enabled || now-hudUsed<2_000_000_000L,now);
        DepthCopy.OPAQUE.idle(now);
        DepthCopy.WORLD.idle(now);
        TerrainViews.begin(enabled,now);
        GlbBloom.begin(enabled);
        PbrBuffer.begin(enabled && RenderProfile.budget.level()<3 && ShaderFx.needsMaterials(),now);
        projection.set(event.getProjectionMatrix()).invert(invProj);
        // AFTER_SKY precedes LevelRenderer's push of the camera rotation onto RenderSystem.
        // The event already carries the view used to draw the world, including third person.
        viewRotation.set(event.getModelViewMatrix()).invert(invView);
        viewProjection.set(projection).mul(event.getModelViewMatrix());
        camera=event.getCamera().getPosition();
        var main=mc.getMainRenderTarget();
        if (enabled && !failed) history.begin(mc.level,event.getCamera().getEntity(),mc.options.getCameraType(),
                main.width,main.height,hdr,now,camera,viewRotation,projection);
        else history.clear();
        int budget=mc.options.graphicsMode().get()==net.minecraft.client.GraphicsStatus.FAST?2:8;
        com.gaodynasty.gdynworld.internal.client.asset.GlbLights.begin(camera,
                enabled && com.gaodynasty.gdynworld.internal.config.GdynClientConfig.modelLights()
                        ? SceneLightTable.painted() ? 24 : Math.max(1,budget-RenderProfile.budget.level()) : 0);
        if(mc.level!=null) {
            partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
            day=mc.level.getTimeOfDay(partial);
            rain=mc.level.getRainLevel(partial);
            thunder=mc.level.getThunderLevel(partial);
            double t=day*Math.PI*2;
            sun.set((float)-Math.sin(t),(float)Math.cos(t),0);
        }
        if(enabled && !failed) ViewPasses.render(camera,now);
        else ViewPasses.idle(now);

    }

    static void finishHistory(boolean completed) {
        if (completed && enabled && !failed) history.finish(camera,projection,viewRotation,invProj,invView,
                sun,partial,day,rain,thunder,WorldPass.jitterX(),WorldPass.jitterY(),published);
        else history.clear();
    }

    static Vec3 camera() { return camera; }

    static void bindHistory(ShaderInstance shader) {
        history.bind(shader,camera,invView,invProj,WorldPass.jitterX(),WorldPass.jitterY());
    }

    static int shadow(boolean fast) {
        return enabled && mainBound()?TerrainViews.sun(camera,sun,fast):0;
    }

    static int directional(float[] request,boolean fast) {
        return canRoute() ? TerrainViews.directional(camera,request,fast) : 0;
    }

    static Vector3f sunlight() { return sun; }

    static int view(float[] origin,float[] params,boolean fast) {
        Vec3 eye=origin!=null && origin.length==3?new Vec3(origin[0],origin[1],origin[2]):camera;
        secondaryOrigin=eye;
        var current=Minecraft.getInstance().gameRenderer.getMainCamera();
        boolean relative=Math.abs(params[3])>=1;
        float yaw=params[0]+(relative?current.getYRot():0);
        float pitch=params[1]+(relative?current.getXRot():0);
        return enabled && mainBound()?TerrainViews.view(eye,yaw,pitch,params[2]>0?params[2]:60,fast):0;
    }

    static SceneFrame publish() {
        if (published==null) {
            var main=Minecraft.getInstance().getMainRenderTarget();
            published=new SceneFrame(camera,new Vec3(sun.x,sun.y,sun.z),main.width,main.height,
                    partial,day,rain,thunder,hdr,projection,viewRotation,invProj,invView);
        }
        return published;
    }

    static boolean worldHdr() { return hdr; }

    static void bindViewOffset(ShaderInstance shader) {
        shader.safeGetUniform("ViewOffset").set((float)(secondaryOrigin.x-camera.x),
                (float)(secondaryOrigin.y-camera.y),(float)(secondaryOrigin.z-camera.z));
    }

    static void bindPost(ShaderInstance shader,int phase) {
        var size=shader.getUniform("SceneSize");
        if (size!=null) {
            var main=Minecraft.getInstance().getMainRenderTarget();
            size.set((float)main.width,(float)main.height);
        }
        shader.safeGetUniform("SceneViewMat").set(viewRotation);
        shader.safeGetUniform("SceneViewProjMat").set(viewProjection);
        shader.safeGetUniform("FrameInfo").set((float)PostStages.code(phase),partial,(float)RenderProfile.budget.level(),WorldPass.hdr()?1f:0f);
        shader.safeGetUniform("EnvironmentInfo").set(day,rain,thunder,hdr?1f:0f);
        SkyInputs.bind(shader);
        ViewPasses.bind(shader);
        GpuRes.bind(shader);
    }

    static long bytes() { return snapshot.bytes()+PbrBuffer.bytes()+targets.bytes()+DepthCopy.OPAQUE.bytes()+DepthCopy.WORLD.bytes()+ViewPasses.bytes()+ObjectPasses.bytes()+GpuRes.bytes()+ZoomPass.bytes(); }

    static int sceneTexture() {
        return enabled && !failed && mainBound() && copy(GL_COLOR_BUFFER_BIT) ? snapshot.color() : 0;
    }

    static boolean canRoute() { return enabled && !failed && mainBound(); }

    static int depthTexture() { return snapshot.depth(); }

    static boolean captureStream(boolean color,boolean depth) {
        int mask=(color?GL_COLOR_BUFFER_BIT:0)|(depth?GL_DEPTH_BUFFER_BIT:0);
        return mask!=0 && canRoute() && copy(mask);
    }

    static int streamColor() { return snapshot.color(); }

    static void invalidate() { snapshot.invalidate(); }

    /** 光影包开关或自定义渲染开关变了（帧边界）：历史、命名目标历史和额外视图都不再可信，恢复后第一帧按无历史处理。 */
    static void ownershipChanged() {
        history.cut();
        targets.invalidate();
        snapshot.invalidate();
        ViewPasses.invalidate();
        if (!RenderMode.custom()) {   // 让出去了：只有我们自己画才用得着的显存全放掉，要回来时按需重建
            FeedbackStream.release();
            ZoomPass.release();
        }
    }
    static void colorChanged() { snapshot.invalidateColor(); }

    static void finishParticles() {
        PbrBuffer.finish();
        if(GlbBloom.pending()) {
            RenderProfile.begin(RenderTimers.Stage.BLOOM);
            try { GlbBloom.finish(enabled && mainBound()); }
            finally { RenderProfile.end(RenderTimers.Stage.BLOOM); }
        } else GlbBloom.finish(false);
        // Early world passes may have sampled before terrain/entities were finished.
        snapshot.invalidate();
    }

    // In a synchronous group only our own passes run. Each restores the target and viewport
    // before returning. Never carry validation or a captured image across a game event.
    static boolean beginGroup() {
        if (postGroup || !canRoute()) return false;
        snapshot.invalidate();
        postGroup=true;
        return true;
    }

    static void endGroup() {
        postGroup=false;
        snapshot.invalidate();
    }

    private static boolean mainBound() {
        if (postGroup) return true;
        var main=Minecraft.getInstance().getMainRenderTarget();
        return SceneSnapshot.compatible(main.frameBufferId,main.width,main.height);
    }

    /**
     * HUD 屏幕效果开始 / 结束。光影包开着时世界通道全部让出（{@code enabled == false}），但到 HUD 这一层光影包已经把
     * 世界合成回主画面，这里只读拷一份颜色给 {@code SceneSampler}；深度不是我们的，照旧不给。
     */
    static void beginScreen() {
        hudScene=!enabled && !failed && Minecraft.getInstance().level!=null && RenderMode.shaderPack();
        snapshot.invalidate();
    }

    static void endScreen() {
        hudScene=false;
        snapshot.invalidate();
    }

    static boolean bind(ShaderInstance shader,boolean color,boolean depth) {
        int mask=(color?GL_COLOR_BUFFER_BIT:0)|(depth?GL_DEPTH_BUFFER_BIT:0);
        if(mask!=0) {
            boolean allowed=enabled || hudScene && !depth;
            if(!allowed || failed || !mainBound() || !copy(mask)) return false;
            if(hudScene) hudUsed=System.nanoTime();
            if(color) shader.setSampler(SCENE,snapshot.color());
            if(depth) shader.setSampler(DEPTH,snapshot.depth());
        }
        // Preserve the sub-block offset even near the world border.
        var local = shader.getUniform("CameraLocal");
        if (local != null) local.set(wrapped(camera.x), wrapped(camera.y), wrapped(camera.z));
        shader.safeGetUniform("CameraPos").set((float)camera.x,(float)camera.y,(float)camera.z);
        shader.safeGetUniform("SunDir").set(sun.x,sun.y,sun.z);
        shader.safeGetUniform("SceneProjMat").set(projection);
        shader.safeGetUniform("InvProjMat").set(invProj);
        shader.safeGetUniform("InvViewMat").set(invView);
        return true;
    }

    static float wrapped(double coordinate) {
        return (float)(coordinate - Math.floor(coordinate / 256.0) * 256.0);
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

    /** 换了资源但着色器没变：曝光、历史帧、命名画面留着，免得画面闪一下；别的放掉，关掉了的也再试一次。 */
    static void refresh() {
        DepthCopy.releaseAll();
        ViewPasses.release();
        GlbBloom.release();
        PbrBuffer.release();
        TerrainViews.release();
        failed=false;
    }

    static void release() {
        DepthCopy.releaseAll();
        ViewPasses.release();
        published=null;
        enabled=failed=hdr=postGroup=hudScene=false;
        hudUsed=0;
        history.clear();
        targets.close();
        snapshot.close();
        RenderProfile.release();
        GlbBloom.release();
        PbrBuffer.release();
        WorldPass.release();
        TerrainViews.release();
    }
}
