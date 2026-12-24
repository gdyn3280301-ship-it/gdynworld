package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.fx.TerrainMaterials;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;


/**
 * 客户端脚本用：按区块层换地形着色器、多输出几张图、给方块分材质 ID。默认什么都不改；登记了才生效，{@code close()} 撤掉，重载脚本自动撤。
 * <pre>{@code
 * var pass = TerrainLayers.pass(TerrainLayers.Layer.CUTOUT_MIPPED)       // 草、树叶这一层
 *         .shader("local:my_terrain")                                    // gdynworld/packs/local/shaders/my_terrain.vsh + .fsh
 *         .output("normal", TerrainLayers.Format.RGBA16F)                 // 片元 layout(location = 1)
 *         .output("material", TerrainLayers.Format.R16UI)                 // 片元 layout(location = 2)，后处理读 terrain:material
 *         .uniform("GrassId", () -> new float[] {TerrainLayers.materialIndex("mypack:grass")})
 *         .install();
 * var grass = TerrainLayers.material("mypack:grass", List.of("minecraft:short_grass", "#minecraft:flowers"), List.of());
 * }</pre>
 * 着色器写法：原版 {@code BLOCK} 顶点格式（Position、Color、UV0、UV2、Normal），要 {@code #version 330}；材质编号
 * {@code layout(location = 5) in uint MaterialId;}（1～{@link #materialLimit()}，0 = 没声明；没有任何材质规则时值无意义）。区块偏移 {@code uniform vec3 ChunkOffset;}，
 * 图集 Sampler0、光照纹理 Sampler2（UV2 是方块光 / 天空光），雾 FogStart / FogEnd / FogColor、ModelViewMat、ProjMat 都由原版填。
 * 输出目标和画面同尺寸，每帧第一次写时清零；后画的原版实体不写它们，要判断像素有没有被挡，就把 {@code gl_FragCoord.z} 也写进一张输出，后处理和场景深度比。
 * 读不透明场景深度：着色器声明 {@code uniform sampler2D OpaqueDepthSampler;}，半透明层画的时候是这一帧不透明物体画完时的深度
 * （水深、折射用），别的层和这一帧还没到不透明边界时是 1.0。太阳 / 月亮方向和相机所在介质见 {@link SkyState}，同名 uniform
 * {@code SunDir}、{@code MoonDir}、{@code CameraMedium} 也会填。
 * 只在原版区块渲染器下生效（见 {@link #unavailable()}）。
 */
public final class TerrainLayers {
    private TerrainLayers() {}

    public enum Layer { SOLID, CUTOUT_MIPPED, CUTOUT, TRANSLUCENT, TRIPWIRE }

    /** 输出目标格式。{@code *UI} 是整数，后处理用 {@code usampler2D}。 */
    public enum Format {
        RGBA8(4, false), RGBA16F(8, false), RG16F(4, false), R16F(2, false),
        R32F(4, false), R16UI(2, true), R32UI(4, true), RGBA16UI(8, true);

        private final int bytes;
        private final boolean integer;

        Format(int bytes, boolean integer) {
            this.bytes = bytes;
            this.integer = integer;
        }

        public int bytes() { return bytes; }
        public boolean integer() { return integer; }
    }

    /**
     * 输出怎么和已有的值合：{@code REPLACE} 直接写（默认），{@code ALPHA} 按片元 alpha 混，{@code ADD} 相加，{@code MIN} / {@code MAX} 取小 / 大
     * （比如把 {@code gl_FragCoord.z} 用 MIN 写进 R32F 得到最近一层透明面的深度）。整数格式只能 REPLACE。
     * 除 REPLACE 以外要显卡支持逐目标混合（OpenGL 4.0 或 ARB_draw_buffers_blend，见 {@link #perTargetBlend()}），不支持时按 REPLACE 写。
     */
    public enum Blend { REPLACE, ALPHA, ADD, MIN, MAX }

    /** {@code clear} 是每帧第一次写之前清成的值（4 个分量；整数格式取整）。 */
    public record Output(String name, Format format, Blend blend, float[] clear) {}

    /** 图集旁路输入，见 {@link Builder#atlasRects()}、{@link Builder#spriteMaterials()}、{@link Builder#atlasData}。 */
    public record AtlasInput(String sampler, Kind kind, String suffix, int fallback) {
        public enum Kind { RECTS, MATERIAL, FRAMES, DATA }
    }

    public static Builder pass(Layer layer) {
        return new Builder(layer);
    }

    /**
     * 远景（视野外的粗地形）也交底色，让光影统一受光：0 号输出写没受光、没加雾的底色，{@code normal}（RGBA16F）写法线和离相机多远，
     * {@code light}（RGBA8）写方块光、天光（0～1）、是不是水（0.75），alpha 为 1。名字和地形通道的输出一样就写进同一张图。
     * 没登记时远景照原版的光照和雾画。
     */
    public static RenderHooks.Binding far(String normal, String light) {
        return TerrainPasses.addFar(new Output(normal, Format.RGBA16F, Blend.REPLACE, new float[4]), new Output(light, Format.RGBA8, Blend.REPLACE, new float[4]));
    }

    /**
     * 材质键对应哪些方块（ID 或 {@code #标签}）和流体（ID，静止和流动算一种）。后登记的覆盖先登记的；每代最多 255 种。
     * 变了以后下一个客户端刻重建区块网格。
     */
    public static RenderHooks.Binding material(String key, List<String> blocks, List<String> fluids) {
        return TerrainMaterials.define(key, blocks, fluids, false);
    }

    /**
     * 含水方块里的流体（含水台阶、含水楼梯、海草所在格的水）单独一个材质键，和 {@link #material} 里同一流体的开阔水面区分开。
     * 没登记的话含水方块里的流体用 {@link #material} 给这种流体的编号。
     */
    public static RenderHooks.Binding waterlogged(String key, List<String> fluids) {
        return TerrainMaterials.define(key, List.of(), fluids, true);
    }

    /**
     * 逐面 / 逐贴图材质：这些方块（ID 或 {@code #标签}）里朝 {@code faces}（空 = 所有面）、贴图匹配 {@code sprites}
     * （贴图 ID 或前缀{@code *}，空 = 不限）的面写这个材质键，盖过 {@link #material} 给整块的编号。和 {@link #material} 共用编号。
     * 例：草方块顶面单独一种 {@code faceMaterial("mypack:grass_top", List.of("minecraft:grass_block"), Set.of(Direction.UP), List.of())}。
     */
    public static RenderHooks.Binding faceMaterial(String key, List<String> blocks, java.util.Set<net.minecraft.core.Direction> faces, List<String> sprites) {
        return TerrainMaterials.defineFaces(key, blocks, faces, sprites);
    }

    /**
     * 当前地形后端能写进顶点的最大材质编号：原版 255，Sodium 31（它的紧凑顶点只空出 5 位）。编号超出的方块按 0 画；
     * 要更多种类时，用 {@link #spriteMaterial}（不受后端限制）或在着色器里按编号再查表。
     */
    public static int materialLimit() {
        return com.gaodynasty.gdynworld.internal.client.RenderMode.terrainBackend() == com.gaodynasty.gdynworld.internal.client.RenderMode.TerrainBackend.SODIUM ? 31 : 255;
    }

    /** 显卡支不支持 REPLACE 以外的 {@link Blend}（逐目标混合）。 */
    public static boolean perTargetBlend() {
        return TerrainPasses.perTargetBlend();
    }

    /**
     * 按贴图分材质：贴图 ID（{@code minecraft:block/oak_log}）或前缀（{@code minecraft:block/oak_*}）。和方块材质分开编号（1～255），
     * 着色器从 {@link Builder#spriteMaterials()} 的整数图按图集 UV 取。改了不用重建区块。
     */
    public static RenderHooks.Binding spriteMaterial(String key, List<String> textures) {
        return com.gaodynasty.gdynworld.internal.client.fx.TerrainAtlas.spriteMaterial(key, textures);
    }

    public static int spriteMaterialIndex(String key) {
        return com.gaodynasty.gdynworld.internal.client.fx.TerrainAtlas.spriteMaterialIndex(key);
    }

    /** 材质键当前的编号（1～255），没有返回 0。区块重建后才变，着色器里比较请每帧取（用 {@link Builder#uniform} 的 Supplier）。 */
    public static int materialIndex(String key) {
        return TerrainMaterials.index(key);
    }

    /** 不能用的第一条原因（代号见 {@link RenderSupport}）；能用返回 null。 */
    @Nullable
    public static String unavailable() {
        return TerrainPasses.unavailable();
    }

    public static final class Builder {
        private final Layer layer;
        private ResourceLocation shader;
        private final List<Output> outputs = new ArrayList<>();
        private final Map<String, Supplier<float[]>> uniforms = new LinkedHashMap<>();
        private final List<AtlasInput> atlas = new ArrayList<>();
        private boolean depthWrite = true;

        private Builder(Layer layer) {
            this.layer = layer;
        }

        public Builder shader(String id) {
            this.shader = ResourceLocation.parse(id);
            return this;
        }

        /** 第 n 个输出写到片元 {@code layout(location = n)}（0 号是画面本身）。同名输出可以被几层一起写。 */
        public Builder output(String name, Format format) {
            return output(name, format, Blend.REPLACE, 0, 0, 0, 0);
        }

        /** 带混合方式和清除值；清除值不足 4 个时补 0。 */
        public Builder output(String name, Format format, Blend blend, float... clear) {
            if (format.integer() && blend != Blend.REPLACE) throw new IllegalArgumentException("Integer outputs only support REPLACE");
            float[] c = new float[4];
            System.arraycopy(clear, 0, c, 0, Math.min(4, clear.length));
            outputs.add(new Output(name, format, blend, c));
            return this;
        }

        /**
         * 这一层写不写场景深度（默认照原版：半透明层也写）。关掉后半透明面不挡住后画的粒子和天气，也不让后面的通道把它当成表面；
         * 自己的深度可以写进一张输出。只在这一层画的时候改，画完恢复。
         */
        public Builder depthWrite(boolean write) {
            this.depthWrite = write;
            return this;
        }

        public Builder uniform(String name, float... values) {
            float[] copy = values.clone();
            uniforms.put(name, () -> copy);
            return this;
        }

        /** 每次画这一层前取一次。 */
        public Builder uniform(String name, Supplier<float[]> values) {
            uniforms.put(name, values);
            return this;
        }

        /**
         * {@code uniform sampler2D AtlasRects;}：按图集网格存每格所在贴图的 {@code (u0, v0, u1, v1)}。
         * 取法 {@code texelFetch(AtlasRects, ivec2(uv * vec2(textureSize(AtlasRects, 0))), 0)}，局部 UV = {@code (uv - r.xy) / (r.zw - r.xy)}。
         * 也可以直接用 {@code #moj_import <gdynworld:terrain_atlas.glsl>} 里的函数。
         */
        public Builder atlasRects() {
            atlas.add(new AtlasInput("AtlasRects", AtlasInput.Kind.RECTS, "", 0));
            return this;
        }

        /** {@code uniform usampler2D AtlasMaterial;}：{@link TerrainLayers#spriteMaterial} 的编号，取法同矩形表。 */
        public Builder spriteMaterials() {
            atlas.add(new AtlasInput("AtlasMaterial", AtlasInput.Kind.MATERIAL, "", 0));
            return this;
        }

        /**
         * {@code uniform usampler2D AtlasFrames;}：动画贴图的帧号，取法同矩形表。{@code r} 当前帧在贴图条里的序号、{@code g} 下一帧、
         * {@code b} 插值进度（0～65535）、{@code a} 帧数（0 = 不是动画）。用来做帧间插值、按帧号去
         * {@link GpuResources#layers} 的纹理数组里取逐帧数据（法线、高光），或让效果和贴图动画同步。
         */
        public Builder atlasFrames() {
            atlas.add(new AtlasInput("AtlasFrames", AtlasInput.Kind.FRAMES, "", 0));
            return this;
        }

        /**
         * 配套数据图集：贴图 {@code ns:block/x} 读资源包里的 {@code ns:textures/block/x<后缀>.png}（LabPBR 法线 {@code _n}、高光 {@code _s}），
         * 排成和方块图集一样的布局，用同一个图集 UV 采样；线性数据，不做颜色处理。没有配套图的地方是 {@code fallbackRgba}（0xRRGGBBAA，
         * 比如法线 {@code 0x8080FFFF}）。第一次用、F3+T 后在后台读图，好之前采样到的是默认值。动画贴图只取第一帧。
         */
        public Builder atlasData(String sampler, String suffix, int fallbackRgba) {
            if (!suffix.matches("[a-z0-9_.-]{1,32}")) throw new IllegalArgumentException("Bad suffix " + suffix);
            atlas.add(new AtlasInput(sampler, AtlasInput.Kind.DATA, suffix, fallbackRgba));
            return this;
        }

        public RenderHooks.Binding install() {
            if (shader == null) throw new IllegalStateException("Terrain pass needs a shader");
            return TerrainPasses.add(layer, shader, outputs, uniforms, atlas, depthWrite);
        }
    }
}
