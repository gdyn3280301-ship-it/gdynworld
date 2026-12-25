package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * 世界光影归谁、区块几何从哪里来：两件事分开判断（见 docs/CLAUDE-RENDER-HOOKS.md「分层设计」）。
 * <ul>
 * <li><b>光影包</b>（{@link Pipeline}）：Iris / Oculus 的公开接口 {@code IrisApi}，反射调用，不加依赖。没装 = {@code NONE}；
 *     查询失败或接口还没就绪 = {@code UNKNOWN}，按开着处理（让出），之后在帧边界有限重试，不会一次失败就永久让出。</li>
 * <li><b>地形后端</b>（{@link TerrainBackend}）：谁在编区块网格、画区块层。启动时定一次。</li>
 * </ul>
 * 状态在每个主帧开头（{@link #frame()}）取一次，同一帧里各处读到的一致；变了 {@link #version()} 加一。
 */
public final class RenderMode {
    private static final Logger LOGGER = LogUtils.getLogger();

    private RenderMode() {}

    public enum Pipeline { NONE, OFF, ON, UNKNOWN }

    /** {@code VANILLA} 原版区块渲染；{@code SODIUM} 受支持的 Sodium 版本；{@code OTHER} 别的区块渲染模组。 */
    public enum TerrainBackend { VANILLA, SODIUM, OTHER }

    private static final boolean HAS_PIPELINE = ModList.get().isLoaded("iris") || ModList.get().isLoaded("oculus");
    private static final String BACKEND_MOD = detectBackendMod();
    private static final TerrainBackend BACKEND = BACKEND_MOD == null ? TerrainBackend.VANILLA
            : BACKEND_MOD.equals("sodium") && sodiumSupported() ? TerrainBackend.SODIUM : TerrainBackend.OTHER;

    private static MethodHandle shaderPack, shadowPass;
    private static int version;
    private static final ShaderPackState STATE = new ShaderPackState(HAS_PIPELINE ? RenderMode::find : null);
    private static Pipeline pipeline = HAS_PIPELINE ? Pipeline.UNKNOWN : Pipeline.NONE;
    private static boolean shadow, custom, initialized;

    private static String detectBackendMod() {
        for (String id : new String[] {"sodium", "embeddium", "rubidium"})
            if (ModList.get().isLoaded(id)) return id;
        return null;
    }

    /** 本地核对过的基线是 Sodium 0.8.13；0.8.x 以外按不认识处理。 */
    private static boolean sodiumSupported() {
        return ModList.get().getModContainerById("sodium")
                .map(c -> c.getModInfo().getVersion().toString().startsWith("0.8."))
                .orElse(false);
    }

    private static boolean lookup() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            var lookup = MethodHandles.publicLookup();
            shaderPack = lookup.findVirtual(api, "isShaderPackInUse", MethodType.methodType(boolean.class)).bindTo(instance);
            try {
                shadowPass = lookup.findVirtual(api, "isRenderingShadowPass", MethodType.methodType(boolean.class)).bindTo(instance);
            } catch (ReflectiveOperationException ignored) {
                shadowPass = null;
            }
            return true;
        } catch (Throwable t) {
            shaderPack = shadowPass = null;
            return false;
        }
    }

    /** 每个主帧开头一次（渲染线程）：取光影包状态、自定义渲染开关，变了加版本号。返回这一帧有没有变。 */
    public static boolean frame() {
        Pipeline next = query();
        boolean nextCustom = GdynClientConfig.customRendering() && !pack(next);
        boolean changed = !initialized || next != pipeline || nextCustom != custom;
        if (changed && initialized) LOGGER.info("Render ownership: shader pack {} -> {}, custom rendering {} -> {}", pipeline, next, custom, nextCustom);
        pipeline = next;
        custom = nextCustom;
        initialized = true;
        if (changed) version++;
        return changed;
    }

    private static java.util.concurrent.Callable<Boolean> find() {
        return lookup() ? () -> {
            try {
                return (boolean) shaderPack.invokeExact();
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        } : null;
    }

    private static Pipeline query() {
        Pipeline now = switch (STATE.frame()) {
            case NONE -> Pipeline.NONE;
            case OFF -> Pipeline.OFF;
            case ON -> Pipeline.ON;
            case UNKNOWN -> Pipeline.UNKNOWN;
        };
        try {
            shadow = now == Pipeline.ON && shadowPass != null && (boolean) shadowPass.invokeExact();
        } catch (Throwable t) {
            shadow = false;
        }
        return now;
    }

    private static boolean pack(Pipeline p) {
        return p == Pipeline.ON || p == Pipeline.UNKNOWN;
    }

    private static void ensure() {
        if (!initialized) frame();
    }

    public static Pipeline pipeline() {
        ensure();
        return pipeline;
    }

    /** 光影包开着，或者状态未知（保守让出）。 */
    public static boolean shaderPack() {
        ensure();
        return pack(pipeline);
    }

    /** Iris 正在画它自己的阴影视图：这时进来的渲染回调不是主画面。 */
    public static boolean shadowPass() {
        if (shadowPass == null || pipeline != Pipeline.ON) return false;
        try {
            return (boolean) shadowPass.invokeExact();
        } catch (Throwable t) {
            return shadow;
        }
    }

    /** 用我们自己的渲染：设置里开着，并且光影包没在接管。 */
    public static boolean custom() {
        ensure();
        return custom;
    }

    public static TerrainBackend terrainBackend() { return BACKEND; }

    /** 接管区块渲染的模组 ID（{@code sodium} / {@code embeddium} / {@code rubidium}），原版返回 null。 */
    public static String terrainMod() { return BACKEND_MOD; }

    /** 光影包状态或自定义渲染开关每变一次加一。 */
    public static int version() {
        ensure();
        return version;
    }

    /** 窗口不在前面时最多画几帧：看得见的 30，收起来的 5。单独拖出去的面板在用时照常。 */
    public static int idleLimit() {
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.isWindowActive() || com.gaodynasty.gdynworld.internal.testing.TestMode.DIR != null || !com.gaodynasty.gdynworld.internal.config.GdynClientConfig.idleFps()) return Integer.MAX_VALUE;
        if (org.lwjgl.glfw.GLFW.glfwGetWindowAttrib(mc.getWindow().getWindow(), org.lwjgl.glfw.GLFW.GLFW_ICONIFIED) != 0) return 5;
        return com.gaodynasty.gdynworld.internal.client.uikit.window.UiWindow.all().isEmpty() ? 30 : Integer.MAX_VALUE;
    }
}
