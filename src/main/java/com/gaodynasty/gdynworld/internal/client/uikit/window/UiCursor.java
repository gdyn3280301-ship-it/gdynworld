package com.gaodynasty.gdynworld.internal.client.uikit.window;

import com.gaodynasty.gdynworld.api.ui.Cursor;
import org.lwjgl.glfw.GLFW;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/** 换系统鼠标的样子。系统没有的那种用箭头。 */
public final class UiCursor {
    private static final Map<Cursor, Long> MADE = new EnumMap<>(Cursor.class);
    private static final Map<Long, Cursor> NOW = new HashMap<>();

    private UiCursor() {}

    public static void set(long window, Cursor want) {
        if (NOW.getOrDefault(window, Cursor.ARROW) == want) return;
        NOW.put(window, want);
        GLFW.glfwSetCursor(window, want == Cursor.ARROW ? 0 : MADE.computeIfAbsent(want, c -> {
            var old = GLFW.glfwSetErrorCallback(null);   // 没有这种样子会报错，不用管
            long made = GLFW.glfwCreateStandardCursor(switch (c) {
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
            GLFW.glfwSetErrorCallback(old);
            return made;
        }));
    }

    static void forget(long window) { NOW.remove(window); }
}
