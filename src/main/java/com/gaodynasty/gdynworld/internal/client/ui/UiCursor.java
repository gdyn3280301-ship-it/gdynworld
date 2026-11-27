package com.gaodynasty.gdynworld.internal.client.ui;

import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

import java.util.EnumMap;
import java.util.Map;

/**
 * Mouse cursor shape for our screens. Each frame: {@link #beginFrame()}, any number of
 * {@link #request} (the highest-priority request wins), then {@link #apply()}.
 */
public final class UiCursor {
    /** In increasing priority. */
    public enum Shape {
        ARROW(0, null),
        CROSSHAIR(GLFW.GLFW_CROSSHAIR_CURSOR, null),
        MOVE(GLFW.GLFW_RESIZE_ALL_CURSOR, null),
        RESIZE_H(GLFW.GLFW_HRESIZE_CURSOR, null),
        RESIZE_V(GLFW.GLFW_VRESIZE_CURSOR, null),
        /** "\" diagonal (top-left / bottom-right corners). Falls back if the platform lacks it. */
        RESIZE_NWSE(GLFW.GLFW_RESIZE_NWSE_CURSOR, RESIZE_H),
        /** "/" diagonal (top-right / bottom-left corners). */
        RESIZE_NESW(GLFW.GLFW_RESIZE_NESW_CURSOR, RESIZE_H);

        final int glfwShape;
        final Shape fallback;

        Shape(int glfwShape, Shape fallback) {
            this.glfwShape = glfwShape;
            this.fallback = fallback;
        }
    }

    private static final Map<Shape, Long> CURSORS = new EnumMap<>(Shape.class);
    private static Shape requested = Shape.ARROW;
    private static Shape current = Shape.ARROW;

    private UiCursor() {}

    public static void beginFrame() {
        requested = Shape.ARROW;
    }

    public static void request(Shape shape) {
        if (shape.ordinal() > requested.ordinal()) {
            requested = shape;
        }
    }

    public static void apply() {
        if (requested != current) {
            set(requested);
        }
    }

    /** Back to the normal arrow (call when the screen closes). */
    public static void reset() {
        requested = Shape.ARROW;
        set(Shape.ARROW);
    }

    private static void set(Shape shape) {
        current = shape;
        GLFW.glfwSetCursor(Minecraft.getInstance().getWindow().getWindow(), handle(shape));
    }

    private static long handle(Shape shape) {
        if (shape == Shape.ARROW) {
            return 0L;
        }
        long h = CURSORS.computeIfAbsent(shape, s -> GLFW.glfwCreateStandardCursor(s.glfwShape));
        return h == 0L && shape.fallback != null ? handle(shape.fallback) : h;
    }
}
