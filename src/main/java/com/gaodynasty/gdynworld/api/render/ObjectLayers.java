package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 客户端脚本用：给实体和方块实体（连同盔甲、手持物、发光层）编对象号和材质，并给出这一帧和上一帧的顶点位置，脚本的着色器把它们再画一遍，
 * 写进自己的输出图（对象号、材质、逐像素速度……）。默认什么都不做：登记了通道才记录，{@code close()} 撤掉，重载脚本自动撤。
 * <pre>{@code
 * var pass = ObjectLayers.pass()
 *         .shader("local:object_motion")                       // object_motion.vsh + .fsh
 *         .output("velocity", TerrainLayers.Format.RG16F)        // 片元 layout(location = 0)，后处理读 object:velocity
 *         .output("object", TerrainLayers.Format.R16UI)          // layout(location = 1)
 *         .entities(e -> e instanceof LivingEntity).maxDistance(48).budget(128)
 *         .install();
 * var armor = ObjectLayers.material("mypack:armor", List.of(), List.of(), List.of("minecraft:textures/models/armor/*"));
 * }</pre>
 * 着色器：原版 {@code NEW_ENTITY} 格式（Position、Color、UV0、UV1、UV2、Normal，位置 0～5），再加两项，必须写明位置：
 * <ul>
 * <li>{@code layout(location = 6) in vec4 PrevPosition;}：同一顶点上一帧的位置（相对<b>上一帧</b>相机），{@code w} = 1 有效、0 无效。
 *     上一帧裁剪坐标 = {@code PrevViewProjMat * vec4(PrevPosition.xyz, 1.0)}。新出现、瞬移（一帧超过 8 格）、换模型或细节档（顶点数变了）、
 *     上一帧没记录、相机切镜时无效，此时 {@code PrevPosition.xyz} 等于当前位置。</li>
 * <li>{@code layout(location = 7) in uvec4 ObjectInfo;}：(对象号 1～, 材质号 0～255, 这个对象里第几种绘制类型（皮肤、盔甲、发光……）, 种类 1 实体 / 2 方块实体 / 3 物理物体)。</li>
 * </ul>
 * {@code ModelViewMat}、{@code ProjMat}（已含抖动）、{@code Sampler0}（这一组的贴图）、{@code Sampler2}（光照纹理）、{@code ColorModulator}、
 * {@code ScreenSize} 照原版填；上一帧矩阵 {@code PrevViewProjMat}、{@code TemporalInfo}（x = 上一帧有效）、{@code FrameJitter}（像素，当前 xy、上一帧 zw）
 * 和 {@code SunDir} 等也会填。{@code #moj_import <gdynworld:object_motion.glsl>} 有算速度的函数（左下为原点的 UV，当前减上一帧，去掉抖动）。
 * <p>什么时候画：所有不透明物体（含实体、方块实体）画完之后、半透明地形之前，深度只读（和场景深度比 LEQUAL，被挡住的不写）。
 * 输出和画面同尺寸，每帧第一次写时清成清除值，后处理用 {@code object:<名字>} 读；这一帧没写过时读不到（通道这一帧不画）。
 * 只记录主画面里原版渲染器画的东西（副视图、阴影不推进上一帧记录）。光影包开着时不记录（见 {@link #unavailable()}）。
 */
public final class ObjectLayers {
    private ObjectLayers() {}

    /** 这一帧记下来的对象。{@code slot} 和着色器里的对象号一致。 */
    public record Tracked(int slot, @Nullable Entity entity, @Nullable BlockPos blockPos, int material, boolean motionValid) {}

    public static Builder pass() {
        return new Builder();
    }

    /**
     * 材质键：实体类型（ID 或 {@code #实体标签}）、方块实体类型（ID）、贴图（完整路径如 {@code minecraft:textures/models/armor/iron_layer_1.png}，
     * 末尾 {@code *} 表示前缀）。贴图规则优先于实体规则（盔甲、鞘翅可以单独一种），后登记的覆盖先登记的；最多 255 种。
     */
    public static RenderHooks.Binding material(String key, List<String> entities, List<String> blockEntities, List<String> textures) {
        return ObjectPasses.material(key, entities, blockEntities, textures);
    }

    /** 材质编号（1～255）；没声明返回 0。 */
    public static int materialIndex(String key) {
        return ObjectPasses.materialIndex(key);
    }

    /** 最近画过的那一帧记下的对象（渲染线程读）。 */
    public static List<Tracked> tracked() {
        return ObjectPasses.tracked();
    }

    /** 不能用时的原因（{@code "shader_pack"}、{@code "custom_rendering_off"}），能用返回 null。 */
    @Nullable
    public static String unavailable() {
        return ObjectPasses.unavailable();
    }

    public static final class Builder {
        private ResourceLocation shader;
        private final List<TerrainLayers.Output> outputs = new ArrayList<>();
        private final Map<String, Supplier<float[]>> uniforms = new LinkedHashMap<>();
        private Predicate<Entity> entities = e -> true;
        private Predicate<BlockEntity> blockEntities = b -> true;
        private double maxDistance = 64;
        private int budget = 256;
        private boolean scene = true;

        private Builder() {}

        public Builder shader(String id) {
            this.shader = ResourceLocation.parse(id);
            return this;
        }

        /** 第 n 个输出写到片元 {@code layout(location = n)}。 */
        public Builder output(String name, TerrainLayers.Format format) {
            return output(name, format, TerrainLayers.Blend.REPLACE, 0, 0, 0, 0);
        }

        public Builder output(String name, TerrainLayers.Format format, TerrainLayers.Blend blend, float... clear) {
            if (format.integer() && blend != TerrainLayers.Blend.REPLACE) throw new IllegalArgumentException("Integer outputs only support REPLACE");
            if (!name.matches("[a-z0-9_]{1,32}")) throw new IllegalArgumentException("Bad output name " + name);
            float[] c = new float[4];
            System.arraycopy(clear, 0, c, 0, Math.min(4, clear.length));
            outputs.add(new TerrainLayers.Output(name, format, blend, c));
            return this;
        }

        /** 记录哪些实体（默认全部）。每帧每个实体问一次，要快。 */
        public Builder entities(Predicate<Entity> filter) {
            this.entities = Objects.requireNonNull(filter);
            return this;
        }

        /** 记录哪些方块实体（默认全部；{@code b -> false} 不记）。 */
        public Builder blockEntities(Predicate<BlockEntity> filter) {
            this.blockEntities = Objects.requireNonNull(filter);
            return this;
        }

        /** 离相机多远以内（默认 64 格）。 */
        public Builder maxDistance(double blocks) {
            this.maxDistance = blocks;
            return this;
        }

        /** 每帧最多几个对象（默认 256，按渲染顺序先到先得）。 */
        public Builder budget(int objects) {
            if (objects < 1 || objects > 4096) throw new IllegalArgumentException("budget 1..4096");
            this.budget = objects;
            return this;
        }

        /** 记不记录物理物体、布、碎块、船上的箱子这些（默认记，种类是 3；船身方块走地形通道）。 */
        public Builder scene(boolean on) {
            this.scene = on;
            return this;
        }

        public Builder uniform(String name, float... values) {
            float[] copy = values.clone();
            uniforms.put(name, () -> copy);
            return this;
        }

        /** 每帧画之前取一次。 */
        public Builder uniform(String name, Supplier<float[]> values) {
            uniforms.put(name, values);
            return this;
        }

        public RenderHooks.Binding install() {
            if (shader == null) throw new IllegalStateException("shader(...) is required");
            if (outputs.isEmpty()) throw new IllegalStateException("At least one output is required");
            return ObjectPasses.add(shader, outputs, uniforms, entities, blockEntities, maxDistance, budget, scene);
        }
    }
}
