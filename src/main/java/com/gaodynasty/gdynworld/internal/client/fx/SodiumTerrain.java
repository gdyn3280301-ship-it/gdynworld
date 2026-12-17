package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.RenderSupport;

/**
 * Sodium 地形后端（「游戏与地形接入」层）。这里不引用任何 Sodium 类：真正的挂点放在只在受支持的 Sodium 存在时才加载的 Mixin 里，
 * 公共脚本接口和着色器契约（BLOCK 格式的属性名、ChunkOffset、Sampler0 / Sampler2、雾 uniform）不随后端变。
 * 每项功能在 Sodium 上通过实机验证后才在 {@link #supports} 里放行；没放行的功能报 {@code terrain_backend_pending}。
 */
final class SodiumTerrain {
    private SodiumTerrain() {}

    /** 设 {@code -Dlordera.sodiumTerrain=false} 关掉 Sodium 地形接入（出问题时让 Sodium 原样画）。 */
    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("lordera.sodiumTerrain"));

    static boolean supports(RenderSupport.Feature feature) {
        // 地形分层（ShaderChunkRendererMixin 换程序）和额外视图（SodiumViews 自建区域绘制列表）已接；对象层不依赖地形后端
        return ENABLED && (feature == RenderSupport.Feature.TERRAIN_LAYERS || feature == RenderSupport.Feature.RENDER_VIEWS);
    }

    private static TerrainAccess views;

    /** Sodium 的地形接入实现，按名字加载（不装 Sodium 时这个类和 Sodium 类都不会被加载）。 */
    static TerrainAccess views() {
        if (views == null) {
            try {
                views = ENABLED ? (TerrainAccess) Class.forName("com.gaodynasty.gdynworld.internal.client.fx.sodium.SodiumViews")
                        .getDeclaredConstructor().newInstance() : TerrainAccess.NONE;
            } catch (Throwable t) {
                com.mojang.logging.LogUtils.getLogger().warn("Sodium terrain access unavailable", t);
                views = TerrainAccess.NONE;
            }
        }
        return views;
    }
}
