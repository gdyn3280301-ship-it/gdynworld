package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.RenderSupport;
import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.logging.LogUtils;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Predicate;

/**
 * 渲染能力判定的唯一入口（{@link RenderSupport}）。每个主帧开头（{@link RenderFrameEvent.Pre}）刷新一次 {@link RenderMode}，
 * 结果按功能缓存到下一次变化；所有权变了在帧边界作废历史（FrameHistory、命名目标历史、额外视图），已注册的脚本通道保留。
 * 地形后端按功能分开放行：某项功能在某个后端通过实机验证后才加进 {@link #verified}。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class RenderCapabilities {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final EnumMap<RenderSupport.Feature, List<String>> cache = new EnumMap<>(RenderSupport.Feature.class);
    private static int cachedVersion = -1;
    private static boolean cachedConfig;

    private record Listener(Runnable run, Class<?> owner) {}

    private static final class Handle implements RenderHooks.Binding {
        final Listener listener;
        Handle(Listener listener) { this.listener = listener; }
        @Override public void close() { listeners.remove(listener); }
    }

    private static final List<Listener> listeners = new ArrayList<>();

    private RenderCapabilities() {}

    /** 这项功能在当前地形后端上是否已接好。Sodium 路径逐项验证后再放行。 */
    private static boolean verified(RenderSupport.Feature feature, RenderMode.TerrainBackend backend) {
        return switch (backend) {
            case VANILLA -> true;
            case SODIUM -> !needsTerrain(feature) || SodiumTerrain.supports(feature);
            case OTHER -> !needsTerrain(feature);
        };
    }

    private static boolean needsTerrain(RenderSupport.Feature feature) {
        return feature == RenderSupport.Feature.TERRAIN_LAYERS || feature == RenderSupport.Feature.RENDER_VIEWS;
    }

    public static List<String> reasons(RenderSupport.Feature feature) {
        boolean config = GdynClientConfig.customRendering();
        int v = RenderMode.version();
        if (v != cachedVersion || config != cachedConfig) {
            cache.clear();
            cachedVersion = v;
            cachedConfig = config;
        }
        return cache.computeIfAbsent(feature, RenderCapabilities::compute);
    }

    private static List<String> compute(RenderSupport.Feature feature) {
        var out = new ArrayList<String>(2);
        if (!GdynClientConfig.customRendering()) out.add("custom_rendering_off");
        switch (RenderMode.pipeline()) {
            case ON -> out.add("shader_pack");
            case UNKNOWN -> out.add("shader_pack_unknown");
            default -> {}
        }
        var backend = RenderMode.terrainBackend();
        if (!verified(feature, backend))
            out.add(backend == RenderMode.TerrainBackend.SODIUM ? "terrain_backend_pending" : "terrain_renderer_unsupported");
        return List.copyOf(out);
    }

    /** 第一条原因，能用返回 null（各功能的 {@code unavailable()}）。 */
    public static String first(RenderSupport.Feature feature) {
        var list = reasons(feature);
        return list.isEmpty() ? null : list.get(0);
    }

    public static RenderHooks.Binding listen(Runnable run) {
        var listener = new Listener(run, ScriptOwner.caller());
        listeners.add(listener);
        return new Handle(listener);
    }

    public static void purge(Predicate<Class<?>> stale) {
        listeners.removeIf(l -> ScriptOwner.stale(stale, l.owner));
    }

    public static void clear() {
        listeners.clear();
    }

    private static long frame;

    /** 主帧编号（每帧开头加一）。 */
    public static long frame() { return frame; }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onFrame(RenderFrameEvent.Pre event) {
        frame++;
        boolean changed = RenderMode.frame();
        com.gaodynasty.gdynworld.internal.client.fx.terrain.Regions.refresh();
        if (!changed) return;
        RenderFrame.ownershipChanged();
        ShaderPackManager.reevaluate();
        for (var l : List.copyOf(listeners)) {
            try {
                l.run.run();
            } catch (Throwable t) {
                LOGGER.error("Render support listener failed; removed", t);
                listeners.remove(l);
            }
        }
    }
}
