package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.fx.ShaderFx;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Main camera snapshot shared by render callbacks. No GL objects or live engine matrices escape. */
public record SceneFrame(Vec3 camera, Vec3 sun, int width, int height, float partialTick,
                         float day, float rain, float thunder, boolean worldHdr,
                         Matrix4f projection, Matrix4f view, Matrix4f inverseProjection, Matrix4f inverseView) {
    public SceneFrame {
        projection=new Matrix4f(projection);
        view=new Matrix4f(view);
        inverseProjection=new Matrix4f(inverseProjection);
        inverseView=new Matrix4f(inverseView);
    }

    /** Available on the render thread during world rendering. Never forces a framebuffer readback. */
    @Nullable public static SceneFrame current() { return ShaderFx.sceneFrame(); }

    /** Call every world frame to retain the camera. Null on first use, cuts and skipped frames. */
    @Nullable public static SceneFrame previous() { return ShaderFx.previousFrame(); }

    /** Global camera cut. Call on the render thread before drawing the new shot. */
    public static void cut() { ShaderFx.cameraCut(); }

    @Override public Matrix4f projection() { return new Matrix4f(projection); }
    @Override public Matrix4f view() { return new Matrix4f(view); }
    @Override public Matrix4f inverseProjection() { return new Matrix4f(inverseProjection); }
    @Override public Matrix4f inverseView() { return new Matrix4f(inverseView); }

    /** Bottom-left UV and device depth, all normalized. Off-screen points can exceed [0,1]. */
    @Nullable public Vec3 project(Vec3 world) {
        var p=new Vector4f((float)(world.x-camera.x),(float)(world.y-camera.y),
                (float)(world.z-camera.z),1).mul(view).mul(projection);
        if (!(p.w>0) || !p.isFinite()) return null;
        return new Vec3(.5+.5*p.x/p.w,.5+.5*p.y/p.w,.5+.5*p.z/p.w);
    }

    /** A caller-supplied depth value, not a query of the GPU depth attachment. */
    @Nullable public Vec3 unproject(double u,double v,double depth) {
        var p=new Vector4f((float)(u*2-1),(float)(v*2-1),(float)(depth*2-1),1)
                .mul(inverseProjection).mul(inverseView);
        if (p.w==0 || !p.isFinite()) return null;
        return camera.add(p.x/(double)p.w,p.y/(double)p.w,p.z/(double)p.w);
    }
}
