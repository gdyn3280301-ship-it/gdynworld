package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.fx.ParticlePasses;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * 粒子和天气（雨、雪）的程序替换。原版粒子和天气都用同一个粒子程序（{@code PARTICLE} 顶点格式：{@code Position}、{@code UV0}、
 * {@code Color}、{@code UV2}，uniform {@code ModelViewMat}、{@code ProjMat}、{@code ColorModulator}、雾 uniform，采样器 {@code Sampler0}
 * 粒子图集或天气贴图、{@code Sampler2} 光照图）。登记后按 {@link Sheet} 换成脚本程序，原版照常提交顶点。
 * <p>
 * 分类：{@code uniform int ParticleSheet;} 是当前批次的 {@link Sheet#ordinal()}，同一个程序可以按类别分支（比如天气单独算折射）。
 * 服务端着色器要自带 {@code .vsh}。{@link GpuResources}、{@link SceneLights} 照常按名字可读。后登记的优先。
 */
public final class ParticleLayers {
    private ParticleLayers() {}

    public enum Sheet {
        /** 方块碎屑（方块图集）。 */
        TERRAIN,
        /** 不透明粒子。 */
        OPAQUE,
        /** 半透明粒子。 */
        TRANSLUCENT,
        /** 自发光粒子（不受光照）。 */
        LIT,
        /** 其他模组或原版自定义类别。 */
        OTHER,
        /** 雨、雪。 */
        WEATHER
    }

    /** 把 {@code sheets} 里这些类别的粒子换成 {@code shader}（服务端 {@code local:名字} 或资源包 ID）。关掉句柄恢复。 */
    public static RenderHooks.Binding program(String shader, Set<Sheet> sheets) {
        return ParticlePasses.program(shader, sheets);
    }

    @Nullable
    public static String unavailable() {
        var r = RenderSupport.reasons(RenderSupport.Feature.PARTICLE_LAYERS);
        return r.isEmpty() ? null : r.get(0);
    }
}
