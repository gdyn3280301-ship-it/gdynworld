package com.gaodynasty.gdynworld.internal.client.fx;

/** 发射层要用的几样东西：画面深度的拷贝、现在的画质档。 */
public final class EmitterScene {
    private EmitterScene() {}

    /** 画面深度，拿不到是 0（柔边就不做）。 */
    public static int depth() { return !ZoomPass.active() && RenderFrame.captureStream(false, true) ? RenderFrame.depthTexture() : 0; }

    /** 自动降档后还留多少粒子，0..1。 */
    public static float share() { return RenderProfile.budget.particles(1000) / 1000f; }

    public static void drawn() { if (!ZoomPass.active()) RenderFrame.colorChanged(); }
}
