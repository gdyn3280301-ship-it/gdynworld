package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.neoforged.fml.ModList;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * 我们自己的渲染（NPC 合批、模型效果着色器）什么时候用：设置里开着，并且没在用光影包。
 * 光影包（Iris / Oculus）会重写整条实体渲染流程，认不出我们自己的缓冲和着色器，这时退回原版的画法让光影接管。
 * 不依赖 Iris：装了才通过它的公开接口 {@code IrisApi.isShaderPackInUse()} 问，没装就当没开。
 */
public final class RenderMode {
    private RenderMode() {}

    private static final boolean HAS_PIPELINE = ModList.get().isLoaded("iris") || ModList.get().isLoaded("oculus");
    private static final MethodHandle SHADER_PACK = HAS_PIPELINE ? find() : null;
    private static boolean queryFailed;

    private static MethodHandle find() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return MethodHandles.publicLookup().findVirtual(api, "isShaderPackInUse", MethodType.methodType(boolean.class)).bindTo(instance);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 正在用光影包。 */
    public static boolean shaderPack() {
        // Unknown pipeline state: leave the other renderer in control.
        if (SHADER_PACK == null || queryFailed) return HAS_PIPELINE;
        try {
            return (boolean) SHADER_PACK.invokeExact();
        } catch (Throwable t) {
            queryFailed=true;
            return true;
        }
    }

    /** 用我们自己的渲染（合批、模型效果）。 */
    public static boolean custom() {
        return GdynClientConfig.customRendering() && !shaderPack();
    }
}
