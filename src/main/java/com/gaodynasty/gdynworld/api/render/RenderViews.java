package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.fx.ViewPasses;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * 客户端脚本用：额外的视图（阴影级联、反射、俯视图……），按脚本给的矩阵把<b>已经编译好的</b>区块和附近的动态模型再画一遍，
 * 不递归调用整套世界渲染、不额外加载区块。默认没有视图；登记了才画，{@code close()} 撤掉，重载脚本自动撤。
 * <pre>{@code
 * for (int i = 0; i < 3; i++) {                                  // 三级阴影，同一张 2048 的深度图集里各占一块
 *     float extent = 8 << (2 * i);
 *     RenderViews.view("mypack:cascade" + i)
 *             .orthographic(() -> SkyState.current().sun().toVector3f(), extent)
 *             .resolution(1024).atlas("mypack:shadows", 2048, (i & 1) * 1024, (i >> 1) * 1024)
 *             .every(i + 1)                                       // 远的级联隔帧更新
 *             .publish("Cascade" + i)                             // 着色器里 Cascade0Matrix / Cascade0Region / Cascade0Info / Cascade0Depth
 *             .install();
 * }
 * }</pre>
 * <b>着色器里读</b>（后处理、地形通道、对象通道都会填）：前缀 {@code P} 由 {@link Builder#publish} 定。
 * <ul>
 * <li>{@code uniform mat4 PMatrix;}：主相机相对坐标（和地形 / 后处理里的世界位置减相机一样）→ 这个视图的裁剪坐标。复用旧结果时已按两次相机位置差修正。</li>
 * <li>{@code uniform vec4 PRegion;}：这个视图在深度图（或图集）里占的 UV 范围 {@code (u0, v0, u1, v1)}；
 *     取样位置 = {@code mix(PRegion.xy, PRegion.zw, clip.xy / clip.w * 0.5 + 0.5)}。</li>
 * <li>{@code uniform vec4 PInfo;}：(有效 1 / 0, 分辨率, 距上次重画的帧数, 图集边长)。</li>
 * <li>{@code uniform sampler2D PDepth;}（深度）和 {@code uniform sampler2D PColor;}（{@link Builder#color()} 时）。</li>
 * </ul>
 * <b>顶点变形一致</b>：{@link Builder#terrainShader} 让视图用和主画面同一个地形程序（{@link TerrainLayers} 那种 {@code BLOCK} 格式着色器，同样的摆动和镂空）：
 * 视图里画的时候 {@code ModelViewMat} 是单位矩阵、{@code ProjMat} 是视图矩阵、{@code ChunkOffset} 相对视图原点，
 * 另有 {@code uniform float ViewPass;} 为 1（主画面为 0），只写 location 0 和深度。不写时用内置程序（原版贴图 × 顶点色，按 alpha 镂空）。
 * <p><b>预算</b>：每帧重画的总像素有上限（普通画质约 400 万，快速画质和自动降档时减半，再降到 0），超了的视图这一帧沿用旧图（{@code PInfo.z} 变大）；
 * 最多 16 个视图。两秒没有任何着色器读过的视图不再重画，再过两秒放掉图。只在原版区块渲染器下、没开光影包时画。
 */
public final class RenderViews {
    private RenderViews() {}

    /** 视图句柄：最近一次画出的矩阵和状态（渲染线程读）。 */
    public interface View extends RenderHooks.Binding {
        /** 最近一次画的时候用的矩阵（相对当时的视图原点）。 */
        Matrix4f matrix();
        /** 最近一次画的时候的视图原点。 */
        Vec3 origin();
        /** 画过至少一次且还没失效。 */
        boolean valid();
    }

    public static Builder view(String id) {
        ResourceLocation.parse(Objects.requireNonNull(id));
        return new Builder(id);
    }

    /** 不能用的第一条原因（代号见 {@link RenderSupport}），能用返回 null。 */
    @Nullable
    public static String unavailable() {
        return ViewPasses.unavailable();
    }

    public static final class Builder {
        public final String id;
        public Supplier<Vec3> origin;
        public Supplier<Matrix4f> matrix;
        public Supplier<Vector3f> direction;
        public float extent, depthRange;
        public Supplier<float[]> perspective;
        public float near = 0.05f, far = 96f;
        public int resolution = 1024, every = 1, atlasSize, atlasX, atlasY, arrayLayers, arrayLayer;
        public String atlas, publish, array;
        public boolean color, terrain = true, entities = true, blockEntities = true;
        public ResourceLocation terrainShader;

        private Builder(String id) {
            this.id = id;
        }

        /** 视图原点（世界坐标），每帧画之前取一次；默认主相机位置。 */
        public Builder origin(Supplier<Vec3> origin) {
            this.origin = Objects.requireNonNull(origin);
            return this;
        }

        /**
         * 正交投影：{@code towardLight} 是从场景指向光源的方向（太阳方向、月亮方向），{@code halfExtent} 是半边长（格）；
         * 投影按分辨率对齐像素，相机移动时阴影边不闪。深度范围默认前后各 2 倍半边长。
         */
        public Builder orthographic(Supplier<Vector3f> towardLight, float halfExtent) {
            if (!(halfExtent >= 1 && halfExtent <= 256)) throw new IllegalArgumentException("halfExtent 1..256");
            this.direction = Objects.requireNonNull(towardLight);
            this.extent = halfExtent;
            this.matrix = null;
            this.perspective = null;
            return this;
        }

        /** 透视投影：每帧取 {@code {偏航, 俯仰, 视野角}}（度，原版相机约定），近远裁剪面见 {@link #range}。 */
        public Builder perspective(Supplier<float[]> yawPitchFov) {
            this.perspective = Objects.requireNonNull(yawPitchFov);
            this.matrix = null;
            this.direction = null;
            return this;
        }

        public Builder range(float near, float far) {
            if (!(near > 0 && far > near && far <= 512)) throw new IllegalArgumentException("0 < near < far <= 512");
            this.near = near;
            this.far = far;
            return this;
        }

        /** 自己算矩阵：输入是相对视图原点的位置，输出裁剪坐标。每帧画之前取一次。 */
        public Builder matrix(Supplier<Matrix4f> matrix) {
            this.matrix = Objects.requireNonNull(matrix);
            this.direction = null;
            this.perspective = null;
            return this;
        }

        /** 边长（像素，64～4096，默认 1024）。 */
        public Builder resolution(int pixels) {
            if (pixels < 64 || pixels > 4096) throw new IllegalArgumentException("resolution 64..4096");
            this.resolution = pixels;
            return this;
        }

        /** 每几帧重画一次（默认 1）。没到的帧沿用旧图，矩阵按相机移动修正。 */
        public Builder every(int frames) {
            if (frames < 1 || frames > 600) throw new IllegalArgumentException("every 1..600");
            this.every = frames;
            return this;
        }

        /** 画进共享深度图集 {@code name}（边长 {@code size}）里从 {@code (x, y)} 起的一块；同一图集的视图共用一张深度纹理。不写就独占一张。 */
        public Builder atlas(String name, int size, int x, int y) {
            if (size < 64 || size > 8192) throw new IllegalArgumentException("atlas size 64..8192");
            this.atlas = name;
            this.atlasSize = size;
            this.atlasX = x;
            this.atlasY = y;
            return this;
        }

        /**
         * 画进共享深度数组 {@code name}（{@code layers} 层，边长 = {@link #resolution}）的第 {@code layer} 层；同一数组的视图分辨率必须一样。
         * 着色器里 {@code uniform sampler2DArray <name>;} 读（级联阴影一次采样任意一级），每个视图的 {@code <前缀>Info.w} 是层号。只有深度。
         */
        public Builder array(String name, int layers, int layer) {
            if (!name.matches("[A-Za-z][A-Za-z0-9_]{0,23}")) throw new IllegalArgumentException("Bad array name " + name);
            if (layers < 1 || layers > 16 || layer < 0 || layer >= layers) throw new IllegalArgumentException("layers 1..16, layer in range");
            this.array = name;
            this.arrayLayers = layers;
            this.arrayLayer = layer;
            return this;
        }

        /** 也画颜色（RGBA8，反射、俯视图用）；图集里的视图只有深度。 */
        public Builder color() {
            this.color = true;
            return this;
        }

        /** 画哪些：地形、实体、方块实体（默认都画）。 */
        public Builder layers(boolean terrain, boolean entities, boolean blockEntities) {
            this.terrain = terrain;
            this.entities = entities;
            this.blockEntities = blockEntities;
            return this;
        }

        /** 地形用这个程序画（和 {@link TerrainLayers} 通道同一个着色器即可共用变形和镂空）。 */
        public Builder terrainShader(String id) {
            this.terrainShader = ResourceLocation.parse(id);
            return this;
        }

        /** 着色器里 uniform 的前缀（字母数字，1～24 个字符）。不写就只能用句柄读矩阵，着色器里拿不到。 */
        public Builder publish(String prefix) {
            if (!prefix.matches("[A-Za-z][A-Za-z0-9_]{0,23}")) throw new IllegalArgumentException("Bad prefix " + prefix);
            this.publish = prefix;
            return this;
        }

        public View install() {
            if (matrix == null && direction == null && perspective == null)
                throw new IllegalStateException("orthographic(...), perspective(...) or matrix(...) is required");
            if (array != null && (atlas != null || color)) throw new IllegalStateException("Array views are depth only and not in an atlas");
            if (atlas != null) {
                if (color) throw new IllegalStateException("Atlas views are depth only");
                if (atlasX < 0 || atlasY < 0 || atlasX + resolution > atlasSize || atlasY + resolution > atlasSize)
                    throw new IllegalArgumentException("Region outside atlas");
            }
            return ViewPasses.add(this);
        }
    }
}
