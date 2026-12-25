package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.fx.ShaderFx;
import com.gaodynasty.gdynworld.internal.client.fx.emitter.EmitterFx;
import com.gaodynasty.gdynworld.internal.client.physics.DecorWorld;
import net.minecraft.client.Minecraft;

/** 画面上飘着的东西。 */
public final class ClientEffects {
    private ClientEffects() {}

    /** 一下全清：原版粒子、粒子发射器、有时限的着色器特效、装饰碎块（布娃娃也算）。一直挂着的着色器特效不动。 */
    public static void clear() {
        var mc = Minecraft.getInstance();
        mc.particleEngine.setLevel(mc.level);   // 原版换世界时就是这样清粒子的
        EmitterFx.clear();
        ShaderFx.clearPassing();
        DecorWorld.clear();
    }
}
