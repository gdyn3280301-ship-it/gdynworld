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
 * 光影核心第二批验收：只改半透明层里的水（玻璃、冰、彩色玻璃照原版算），水的颜色按不透明深度算出的水厚度变深；
 * 最近一层透明面的深度用 MIN 写进 water_depth；水下按相机所在介质加一层暗角；手持物阶段给手描一圈边。
 * 「显示」：0 照原版（通道装着但结果应和原版一样）、1 水厚度、2 流向、3 面和液面（侧面红、顶面绿按液面高度、含水方块里的水蓝）。
 */
public final class WaterSurface extends ClientScript {
    static final Param.Int MODE = Param.integer("mode", 1).range(0, 3);
    static final Param.Bool DEPTH_WRITE = Param.bool("depth_write", true);
    static final Param.Bool HAND_RIM = Param.bool("hand_rim", true);

    private final List<RenderHooks.Binding> bindings = new ArrayList<>();
    private RenderHooks.Binding pass;
    private long medium, rim;
    private boolean depthWrite = true, rimShown;

    @Override
    public void init() {
        String why = TerrainLayers.unavailable();
        if (why != null) {
            LogUtils.getLogger().warn("WaterSurface inactive: {}", why);
            return;
        }
        if (!TerrainLayers.perTargetBlend()) LogUtils.getLogger().info("WaterSurface: no per-target blending, water_depth written with REPLACE");
        bindings.add(TerrainLayers.material("demo:water", List.of(), List.of("minecraft:water")));
        bindings.add(TerrainLayers.waterlogged("demo:water_in_block", List.of("minecraft:water")));
        bindings.add(TerrainLayers.spriteMaterial("demo:flow", List.of("minecraft:block/water_flow")));
        depthWrite = DEPTH_WRITE.get(this);
        installPass();
        medium = ClientShaders.screen("server:water_medium", Shaders.screen().loop()
                .uniform("WorldPost", 1).uniform("PostOrder", 250));
    }

    private void installPass() {
        if (pass != null) pass.close();
        pass = TerrainLayers.pass(TerrainLayers.Layer.TRANSLUCENT)
                .shader("server:water_surface")
                .output("water_depth", TerrainLayers.Format.R32F, TerrainLayers.Blend.MIN, 1, 1, 1, 1)
                .spriteMaterials()
                .depthWrite(depthWrite)
                .uniform("WaterId", () -> new float[] {TerrainLayers.materialIndex("demo:water")})
                .uniform("LoggedId", () -> new float[] {TerrainLayers.materialIndex("demo:water_in_block")})
                .uniform("FlowSprite", () -> new float[] {TerrainLayers.spriteMaterialIndex("demo:flow")})
                .uniform("Mode", () -> new float[] {MODE.get(this)})
                .install();
    }

    @Override
    public void tick() {
        if (pass == null) return;
        if (DEPTH_WRITE.get(this) != depthWrite) {
            depthWrite = !depthWrite;
            installPass();
        }
        boolean wantRim = HAND_RIM.get(this);
        if (wantRim != rimShown) {
            rimShown = wantRim;
            if (rim != 0) ClientShaders.stop(rim);
            rim = wantRim ? ClientShaders.screen("server:hand_rim", Shaders.screen().loop()
                    .uniform("WorldPost", 1).uniform("PostStage", 11)) : 0;
        }
    }

    @Override
    public void close() {
        if (medium != 0) ClientShaders.stop(medium);
        if (rim != 0) ClientShaders.stop(rim);
        medium = rim = 0;
        rimShown = false;
        if (pass != null) pass.close();
        pass = null;
        for (var b : bindings) b.close();
        bindings.clear();
    }
}
