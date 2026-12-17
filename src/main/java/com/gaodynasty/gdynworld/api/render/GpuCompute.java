package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.fx.ComputePasses;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * 计算着色器通道（只在客户端、渲染线程用）。程序读写 {@link GpuResources} 建的资源：着色器里声明
 * {@code layout(rgba16f) uniform image3D <名字>Image;}（缓冲纹理用 {@code imageBuffer}，纹理数组 {@code image2DArray}）就能写，
 * 声明同名 {@code sampler*} 就能读；写完的资源在后面的地形、对象、后处理着色器里照常按名字采样。
 * <p>
 * 自动 uniform：{@code float Time}（秒）、{@code uint FrameIndex}、{@code vec3 CameraPos}、{@code vec3 SunDir}、{@code uint LightCount}。
 * 每次派发后插内存屏障（图像、纹理读取、缓冲），后面的绘制看得到写入。
 * <p>
 * 要 OpenGL 4.3（或 ARB_compute_shader + ARB_shader_image_load_store）；不够时 {@link #unavailable()} 报 {@code compute_unsupported}，
 * {@link #program} 照样返回句柄但派发什么也不做，脚本可以准备 CPU 兜底。以后换 Vulkan 只换执行层，这里的写法和 GLSL 契约不变。
 */
public final class GpuCompute {
    private GpuCompute() {}

    /** 派发时机。 */
    public enum Stage {
        /** 天空画完、地形之前（这一帧的相机已定）。 */
        BEFORE_TERRAIN,
        /** 世界画完、手和界面之前。 */
        AFTER_LEVEL
    }

    @Nullable
    public static String unavailable() {
        return ComputePasses.unavailable();
    }

    /** 程序：源码直接给（客户端脚本里写字符串，随脚本同步到联机客户端）。同 ID 再登记会替换。 */
    public static Program program(String id, String source) {
        return ComputePasses.program(id, source, null);
    }

    /** 程序：从资源包读 {@code assets/<命名空间>/shaders/compute/<路径>.comp}（资源重载时重读）。 */
    public static Program program(ResourceLocation resource) {
        return ComputePasses.program(resource.toString(), null, resource);
    }

    public interface Program extends RenderHooks.Binding {
        String id();

        /** 编译失败的信息；没编或编好返回 null。 */
        @Nullable String error();

        /** 自定义 uniform（float / vec2 / vec3 / vec4，按数组长度），每次派发前取。 */
        Program uniform(String name, Supplier<float[]> value);

        /** 现在派发（渲染线程）。返回是否真的派发了。 */
        boolean dispatch(int groupsX, int groupsY, int groupsZ);

        /** 每帧在 {@code stage} 派发；{@code groups} 每帧取 {x, y, z}，返回 null 跳过这一帧。关掉返回的句柄停。 */
        RenderHooks.Binding every(Stage stage, Supplier<int[]> groups);
    }
}
