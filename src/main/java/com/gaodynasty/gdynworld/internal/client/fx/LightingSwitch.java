package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.RenderSupport;
import net.minecraft.client.Minecraft;

/** 原版光照开关的判断（LightTextureMixin 用）。光影包接管或自定义渲染关掉时不改。 */
public final class LightingSwitch {
    private LightingSwitch() {}

    public static boolean flat(float partial) {
        if (!RenderHooks.VANILLA_LIGHT.active() || RenderCapabilities.first(RenderSupport.Feature.WORLD_POST) != null) return false;
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        return !RenderHooks.VANILLA_LIGHT.apply(new RenderHooks.Frame(camera, partial), true);
    }
}
