package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.fx.RenderCapabilities;

import java.util.List;

/**
 * 客户端脚本用：哪些渲染能力现在能用、不能用的全部原因、谁在管世界光影和区块几何。
 * 各功能的 {@code unavailable()}（{@link TerrainLayers}、{@link ObjectLayers}、{@link RenderViews}）都按这里的规则判断，返回第一条原因。
 * <p><b>原因代号</b>（按先后）：{@code custom_rendering_off}（设置里关了自定义渲染）、{@code shader_pack}（Iris 光影包开着）、
 * {@code shader_pack_unknown}（装了 Iris 但状态查不到，保守让出，之后自动重试）、{@code terrain_backend_pending}（受支持的 Sodium，
 * 这项功能的 Sodium 路径还没通过实机验证）、{@code terrain_renderer_unsupported}（不认识的区块渲染模组或版本）。
 * 状态在每个主帧开头取一次，同一帧内一致；变了 {@link #version()} 加一，{@link #onChange} 在下一帧开头通知。
 */
public final class RenderSupport {
    private RenderSupport() {}

    public enum Feature {
        /** {@link TerrainLayers}：地形分层程序、材质、地形输出。依赖地形后端。 */
        TERRAIN_LAYERS,
        /** {@link ObjectLayers}：实体和方块实体的对象号、速度。 */
        OBJECT_LAYERS,
        /** {@link RenderViews}：额外视图和阴影。依赖地形后端。 */
        RENDER_VIEWS,
        /** 世界后处理（{@code WorldPost} 着色器、场景颜色和深度输入）。 */
        WORLD_POST,
        /** {@link ParticleLayers}：粒子和天气的程序替换。 */
        PARTICLE_LAYERS
    }

    /** 这项功能现在不能用的全部原因（空 = 能用）。 */
    public static List<String> reasons(Feature feature) {
        return RenderCapabilities.reasons(feature);
    }

    public static boolean available(Feature feature) {
        return RenderCapabilities.reasons(feature).isEmpty();
    }

    /** 光影包状态：{@code none}（没装）、{@code off}、{@code on}、{@code unknown}。 */
    public static String shaderPack() {
        return RenderMode.pipeline().name().toLowerCase(java.util.Locale.ROOT);
    }

    /** 地形后端：{@code vanilla}、{@code sodium}，或者不认识的区块渲染模组 ID。 */
    public static String terrainBackend() {
        return switch (RenderMode.terrainBackend()) {
            case VANILLA -> "vanilla";
            case SODIUM -> "sodium";
            case OTHER -> RenderMode.terrainMod();
        };
    }

    public static int version() {
        return RenderMode.version();
    }

    /** 状态变了（光影包开关、自定义渲染开关）时在主帧开头调用；{@code close()} 撤掉，重载脚本自动撤。 */
    public static RenderHooks.Binding onChange(Runnable listener) {
        return RenderCapabilities.listen(listener);
    }
}
