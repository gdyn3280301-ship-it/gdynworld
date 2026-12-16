package visuals;

import com.gaodynasty.gdynworld.api.render.ObjectLayers;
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
 * 光影核心第三批验收（11、12）：把 48 格内的实体和方块实体再画一遍，写逐像素速度和对象号，后处理按「显示」可视化。
 * 0 速度（方向着色、无效洋红）、1 对象号、2 材质（盔甲单独一种）、3 绘制类型序号（皮肤、盔甲、发光层各一种颜色）。
 */
public final class ObjectMotion extends ClientScript {
    static final Param.Int MODE = Param.integer("mode", 0).range(0, 3);

    private final List<RenderHooks.Binding> bindings = new ArrayList<>();
    private long view;
    private int shown = -1;

    @Override
    public void init() {
        String why = ObjectLayers.unavailable();
        if (why != null) {
            LogUtils.getLogger().warn("ObjectMotion inactive: {}", why);
            return;
        }
        bindings.add(ObjectLayers.material("demo:armor", List.of(), List.of(), List.of("minecraft:textures/models/armor/*")));
        bindings.add(ObjectLayers.material("demo:npc", List.of("gdynworld:npc"), List.of(), List.of()));
        bindings.add(ObjectLayers.material("demo:chest", List.of(), List.of("minecraft:chest", "minecraft:trapped_chest", "minecraft:ender_chest"), List.of()));
        bindings.add(ObjectLayers.pass()
                .shader("server:object_motion")
                .output("velocity", TerrainLayers.Format.RGBA16F)
                .output("object", TerrainLayers.Format.RGBA16UI)
                .maxDistance(48)
                .budget(256)
                .install());
    }

    @Override
    public void tick() {
        if (bindings.isEmpty()) return;
        int mode = MODE.get(this);
        if (mode == shown) return;
        shown = mode;
        if (view != 0) ClientShaders.stop(view);
        view = ClientShaders.screen("server:object_view", Shaders.screen().loop()
                .uniform("WorldPost", 1).uniform("PostOrder", 300).uniform("Mode", mode)
                .texture("@input:VelocitySampler", "object:velocity")
                .texture("@input:ObjectSampler", "object:object"));
    }

    @Override
    public void close() {
        if (view != 0) ClientShaders.stop(view);
        view = 0;
        shown = -1;
        for (var b : bindings) b.close();
        bindings.clear();
    }
}
