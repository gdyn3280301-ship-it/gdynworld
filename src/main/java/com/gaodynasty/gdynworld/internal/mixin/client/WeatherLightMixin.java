package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.ParticlePasses;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;

/** 天气绘制期间：粒子程序替换按 WEATHER 类别选。 */
@Mixin(LevelRenderer.class)
public abstract class WeatherLightMixin {
    @WrapMethod(method = "renderSnowAndRain", require = 0)
    private void gdynworld$weather(LightTexture light, float partial, double x, double y, double z, Operation<Void> original) {
        ParticlePasses.weather(true);
        try {
            original.call(light, partial, x, y, z);
        } finally {
            ParticlePasses.weather(false);
        }
    }
}
