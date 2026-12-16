package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.SceneFrame;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Only a successfully completed main frame may become the next frame's reference. */
final class FrameHistory {
    private final Matrix4f projection=new Matrix4f(), view=new Matrix4f(), invProj=new Matrix4f(),
            invView=new Matrix4f(), vp=new Matrix4f(), clip=new Matrix4f();
    private final Vector3f sun=new Vector3f();
    private Vec3 camera=Vec3.ZERO;
    private Object level, eye, mode;
    private int width,height,age;
    private boolean hdr, committed, requested, valid, computed;
    private long stamp;
    private float elapsed,partial,day,rain,thunder,jx,jy;
    private SceneFrame published;

    void cut() {
        valid=committed=computed=false;
        age=0;
        elapsed=0;
        published=null;
    }

    void clear() {
        level=eye=mode=null;
        committed=requested=valid=computed=false;
        published=null;
        age=0;
    }

    void begin(Object world,Object entity,Object perspective,int w,int h,boolean floating,
               long now,Vec3 position,Matrix4f rotation,Matrix4f proj) {
        long dt=now-stamp;
        valid=committed && level==world && eye==entity && mode==perspective && width==w && height==h
                && floating==hdr && dt>0 && dt<=500_000_000L && camera.distanceToSqr(position)<=256
                && view.m02()*rotation.m02()+view.m12()*rotation.m12()+view.m22()*rotation.m22()>.5f
                && similar(projection.m00(),proj.m00()) && similar(projection.m11(),proj.m11());
        elapsed=valid ? dt*1e-9f : 0;
        age=valid ? Math.min(age+1,16_777_215) : 0;
        level=world;
        eye=entity;
        mode=perspective;
        width=w;
        height=h;
        hdr=floating;
        stamp=now;
        requested=committed=computed=false;
        if (!valid) published=null;
    }

    private static boolean similar(float a,float b) {
        float ratio=a/b;
        return ratio>=.75f && ratio<=1.333334f;
    }

    boolean request() { requested=true; return valid; }

    void finish(Vec3 position,Matrix4f proj,Matrix4f rotation,Matrix4f inverseProjection,
                Matrix4f inverseView,Vector3f light,float tick,float time,float wet,float storm,
                float jitterX,float jitterY,SceneFrame current) {
        if (!requested || level==null || !proj.isFinite() || !rotation.isFinite()
                || !inverseProjection.isFinite() || !inverseView.isFinite() || !Double.isFinite(position.lengthSqr())) {
            clear();
            return;
        }
        camera=position;
        projection.set(proj);
        view.set(rotation);
        invProj.set(inverseProjection);
        invView.set(inverseView);
        vp.set(proj).mul(rotation);
        sun.set(light);
        partial=tick;
        day=time;
        rain=wet;
        thunder=storm;
        jx=jitterX;
        jy=jitterY;
        published=current;
        committed=true;
        valid=requested=false;
    }

    SceneFrame previous() {
        if (!request()) return null;
        if (published==null) published=new SceneFrame(camera,new Vec3(sun.x,sun.y,sun.z),width,height,
                partial,day,rain,thunder,hdr,projection,view,invProj,invView);
        return published;
    }

    Matrix4f reprojection(Vec3 position,Matrix4f inverseView,Matrix4f inverseProjection) {
        if (!computed) {
            if (valid) clip.set(vp).translate((float)(position.x-camera.x),(float)(position.y-camera.y),
                    (float)(position.z-camera.z)).mul(inverseView).mul(inverseProjection);
            else clip.identity();
            computed=true;
        }
        return clip;
    }

    void bind(ShaderInstance shader,Vec3 position,Matrix4f inverseView,Matrix4f inverseProjection,
              float jitterX,float jitterY) {
        request();
        shader.safeGetUniform("TemporalInfo").set(valid?1f:0f,elapsed,(float)(age%4096),(float)age);
        shader.safeGetUniform("FrameJitter").set(jitterX,jitterY,valid?jx:jitterX,valid?jy:jitterY);
        var transform=shader.getUniform("ClipToPrevious");
        if (transform!=null) transform.set(reprojection(position,inverseView,inverseProjection));
        shader.safeGetUniform("PrevCameraDelta").set(valid?(float)(position.x-camera.x):0f,
                valid?(float)(position.y-camera.y):0f,valid?(float)(position.z-camera.z):0f);
        shader.safeGetUniform("PrevProjMat").set(valid?projection:identity);
        shader.safeGetUniform("PrevViewMat").set(valid?view:identity);
        shader.safeGetUniform("PrevViewProjMat").set(valid?vp:identity);
        shader.safeGetUniform("PrevInvProjMat").set(valid?invProj:identity);
        shader.safeGetUniform("PrevInvViewMat").set(valid?invView:identity);
    }

    private final Matrix4f identity=new Matrix4f();
}
