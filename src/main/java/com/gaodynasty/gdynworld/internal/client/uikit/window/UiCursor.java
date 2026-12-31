package com.gaodynasty.gdynworld.internal.client.uikit.window;

import com.gaodynasty.gdynworld.api.ui.Cursor;
import org.lwjgl.glfw.GLFW;

import java.util.EnumMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Map;

/** 换系统鼠标的样子。系统没有的那种用箭头。 */
public final class UiCursor {
    private static final Map<Cursor, Long> MADE = new EnumMap<>(Cursor.class);
    private static final Long2ObjectOpenHashMap<Cursor> NOW = new Long2ObjectOpenHashMap<>();
    private static Cursor requested = Cursor.ARROW;

    public static void beginFrame() { requested = Cursor.ARROW; }

    private static int priority(Cursor cursor) {
        return switch (cursor) {
            case ARROW -> 0;
            case CROSS -> 1;
            case MOVE -> 2;
            case RESIZE_X -> 3;
            case RESIZE_Y -> 4;
            case RESIZE_DOWN -> 5;
            case RESIZE_UP -> 6;
            default -> 1;
        };
    }

    public static void request(Cursor cursor) {
        if (priority(cursor) > priority(requested)) requested = cursor;
    }

    public static void apply() {
        set(net.minecraft.client.Minecraft.getInstance().getWindow().getWindow(), requested);
    }

    public static void reset() { beginFrame(); apply(); }

    private UiCursor() {}

    public static void set(long window, Cursor want) {
        if (NOW.getOrDefault(window, Cursor.ARROW) == want) return;
        NOW.put(window, want);
        long handle = want == Cursor.ARROW ? 0L : handle(want);
        if (handle == 0 && (want == Cursor.RESIZE_DOWN || want == Cursor.RESIZE_UP)) handle = handle(Cursor.RESIZE_X);
        GLFW.glfwSetCursor(window, handle);
    }

    private static long handle(Cursor want) {
        return MADE.computeIfAbsent(want, c -> {
            var old = GLFW.glfwSetErrorCallback(null);   // 没有这种样子会报错，不用管
            try {
                return GLFW.glfwCreateStandardCursor(switch (c) {
                case TEXT -> GLFW.GLFW_IBEAM_CURSOR;
                case CROSS -> GLFW.GLFW_CROSSHAIR_CURSOR;
                case RESIZE_X -> GLFW.GLFW_HRESIZE_CURSOR;
                case RESIZE_Y -> GLFW.GLFW_VRESIZE_CURSOR;
                case RESIZE_DOWN -> 0x00036007;   // GLFW 3.4：左上到右下
                case RESIZE_UP -> 0x00036008;     // 左下到右上
                case MOVE -> 0x00036009;   // GLFW 3.4 的四向箭头
                case NO -> 0x0003600A;
                default -> GLFW.GLFW_HAND_CURSOR;
                });
            } finally {
                GLFW.glfwSetErrorCallback(old);
            }
        });
    }

    static void forget(long window) { NOW.remove(window); }
}
