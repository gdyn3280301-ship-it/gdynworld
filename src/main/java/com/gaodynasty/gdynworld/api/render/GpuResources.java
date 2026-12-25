package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.fx.GpuRes;

/**
 * 通用 GPU 资源（客户端脚本用）：按名字建缓冲纹理、3D 纹理和纹理数组，局部更新，任何地形 / 对象 / 后处理着色器声明同名采样器就能读。
 * <ul>
 *   <li>{@link #buffer}：着色器里 {@code uniform samplerBuffer 名字;}（整数格式用 {@code usamplerBuffer}），{@code texelFetch} 读。</li>
 *   <li>{@link #volume}：{@code uniform sampler3D 名字;}（整数 {@code usampler3D}）。</li>
 *   <li>{@link #layers}：{@code uniform sampler2DArray 名字;}（整数 {@code usampler2DArray}）。</li>
 * </ul>
 * 同时可选 {@code uniform vec4 名字Size;}（宽、高、深或层数、每格分量数）。同名再建会顶掉旧的。脚本重载或卸载时自动释放。
 * 只在渲染线程调用（客户端脚本的 tick / render 回调就是）。基线 OpenGL 3.3；更高的能力用 {@link #supports} 查，缺了不要硬用。
 */
public final class GpuResources {
    private GpuResources() {}

    /** 纹素格式。缓冲纹理只收 32 位格式（R32F、RGBA32F、R32UI、RGBA32UI）。 */
    public enum Format {
        R8(1, false), RGBA8(4, false), R16F(1, false), RGBA16F(4, false), R32F(1, false), RGBA32F(4, false), R32UI(1, true), RGBA32UI(4, true);

        public final int components;
        public final boolean integer;

        Format(int components, boolean integer) {
            this.components = components;
            this.integer = integer;
        }
    }

    /** 设备能力。BUFFER_TEXTURE、TEXTURE_3D、TEXTURE_ARRAY 是基线；COMPUTE、STORAGE_BUFFER 要 OpenGL 4.3。 */
    public enum Feature { BUFFER_TEXTURE, TEXTURE_3D, TEXTURE_ARRAY, PER_TARGET_BLEND, COMPUTE, STORAGE_BUFFER }

    public static boolean supports(Feature feature) { return GpuRes.supports(feature); }

    /** 这类资源的最大边长（3D 纹理、数组层数、缓冲纹素数）。 */
    public static int maxSize(Feature feature) { return GpuRes.maxSize(feature); }

    /** 缓冲纹理，{@code texels} 个纹素。 */
    public static Buffer buffer(String name, Format format, int texels) { return GpuRes.buffer(name, format, texels); }

    /** 3D 纹理。{@code linear} 线性过滤（整数格式恒为最近邻）。 */
    public static Volume volume(String name, Format format, int width, int height, int depth, boolean linear) {
        return GpuRes.volume(name, format, width, height, depth, linear);
    }

    /** 2D 纹理数组。 */
    public static Layers layers(String name, Format format, int width, int height, int layers, boolean linear) {
        return GpuRes.layers(name, format, width, height, layers, linear);
    }

    /** 已建资源共占的显存（估算，字节）。 */
    public static long bytes() { return GpuRes.bytes(); }

    public interface Resource extends AutoCloseable {
        String name();
        Format format();
        long bytes();
        boolean closed();
        @Override void close();
    }

    /** 缓冲纹理：从第 {@code offset} 个纹素起写；数组长度是纹素数 × 分量数。 */
    public interface Buffer extends Resource {
        int texels();
        void set(int offset, float[] data);
        void set(int offset, int[] data);
    }

    /** 3D 纹理：写一个长方体区域，数据按 x 最快、z 最慢排。 */
    public interface Volume extends Resource {
        int width();
        int height();
        int depth();
        void set(int x, int y, int z, int w, int h, int d, float[] data);
        void set(int x, int y, int z, int w, int h, int d, int[] data);
        /** RGBA8 一格一个 int（低位是红），比浮点快得多。 */
        void pack(int x, int y, int z, int w, int h, int d, int[] rgba);
        /** 超出 0～1 的坐标绕回来（无缝平铺的噪声用）；默认是停在边上。 */
        Volume repeat();
    }

    /** 纹理数组：写某一层的一个矩形区域。 */
    public interface Layers extends Resource {
        int width();
        int height();
        int layers();
        void set(int layer, int x, int y, int w, int h, float[] data);
        void set(int layer, int x, int y, int w, int h, int[] data);
    }
}
