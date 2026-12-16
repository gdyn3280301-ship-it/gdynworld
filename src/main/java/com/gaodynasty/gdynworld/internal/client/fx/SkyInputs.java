package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.SkyState;
import net.minecraft.client.renderer.ShaderInstance;

/** 每帧算一次 {@link SkyState}，填进着色器的 SunDir / MoonDir / CameraMedium。没声明这些 uniform 的着色器什么也不做。 */
final class SkyInputs {
    private static int frame = -1;
    private static SkyState state;

    private SkyInputs() {}

    static void bind(ShaderInstance s) {
        var sun = s.getUniform("SunDir");
        var moon = s.getUniform("MoonDir");
        var medium = s.getUniform("CameraMedium");
        if (sun == null && moon == null && medium == null) return;
        if (frame != ShaderFx.frameId()) {
            frame = ShaderFx.frameId();
            state = SkyState.current();
        }
        if (state == null) return;
        if (sun != null) sun.set((float) state.sun().x, (float) state.sun().y, (float) state.sun().z);
        if (moon != null) moon.set((float) state.moon().x, (float) state.moon().y, (float) state.moon().z);
        if (medium != null) medium.set(state.mediumCode(), state.effects().ordinal(), state.skyLight() ? 1f : 0f, state.skyDarken());
    }
}
