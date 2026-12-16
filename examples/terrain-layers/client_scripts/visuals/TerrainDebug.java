package visuals;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.TerrainLayers;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import com.mojang.logging.LogUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 地形分层第一批验收：橡木原木和橡木（共用 oak_log 贴图）分到不同材质，草和花用外部顶点着色器摆动，
 * 原木顶面贴图另分一种贴图材质。后处理按「显示」参数画：0 不显示（只摆草）、1 方块材质、2 法线（有 LabPBR 法线图时按它扰动）、
 * 3 原始光照、4 贴图内局部 UV（顶面贴图材质的像素偏蓝）。
 */
public final class TerrainDebug extends ClientScript {
    static final Param.Int MODE = Param.integer("mode", 1).range(0, 4);

    private final List<RenderHooks.Binding> bindings = new ArrayList<>();
    private long view;
    private int shown = -1;

    @Override
    public void init() {
        String why = TerrainLayers.unavailable();
        if (why != null) {
            LogUtils.getLogger().warn("TerrainDebug inactive: {}", why);
            return;
        }
        bindings.add(TerrainLayers.material("demo:log", List.of("minecraft:oak_log"), List.of()));
        bindings.add(TerrainLayers.material("demo:wood", List.of("minecraft:oak_wood"), List.of()));
        bindings.add(TerrainLayers.material("demo:grass", List.of("minecraft:short_grass", "#minecraft:small_flowers"), List.of()));
        bindings.add(TerrainLayers.spriteMaterial("demo:log_top", List.of("minecraft:block/oak_log_top", "minecraft:block/stripped_*")));
        for (var layer : List.of(TerrainLayers.Layer.SOLID, TerrainLayers.Layer.CUTOUT_MIPPED, TerrainLayers.Layer.CUTOUT)) {
            bindings.add(TerrainLayers.pass(layer)
                    .shader("server:terrain_debug")
                    .output("normal", TerrainLayers.Format.RGBA16F)
                    .output("material", TerrainLayers.Format.R16UI)
                    .output("light", TerrainLayers.Format.RGBA8)
                    .output("local", TerrainLayers.Format.RGBA8)
                    .atlasRects()
                    .spriteMaterials()
                    .atlasData("NormalAtlas", "_n", 0x8080FFFF)
                    .uniform("GrassId", () -> new float[] {TerrainLayers.materialIndex("demo:grass")})
                    .uniform("Clock", () -> new float[] {(System.nanoTime() % 1_000_000_000_000L) / 1e9f})
                    .install());
        }
    }

    @Override
    public void tick() {
        if (bindings.isEmpty()) return;
        int mode = MODE.get(this);
        if (mode == shown) return;
        shown = mode;
        if (view != 0) ClientShaders.stop(view);
        view = 0;
        if (mode == 0) return;
        var look = Shaders.screen().loop()
                .uniform("WorldPost", 1).uniform("PostOrder", 300).uniform("Mode", mode)
                .texture("@input:NormalSampler", "terrain:normal")
                .texture("@input:MaterialSampler", "terrain:material")
                .texture("@input:LightSampler", "terrain:light")
                .texture("@input:LocalSampler", "terrain:local");
        view = ClientShaders.screen("server:terrain_view", look);
    }

    @Override
    public void close() {
        if (view != 0) ClientShaders.stop(view);
        view = 0;
        for (var b : bindings) b.close();
        bindings.clear();
    }
}
