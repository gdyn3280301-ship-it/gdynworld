package com.gaodynasty.gdynworld.internal.client.ui;

import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

import java.util.EnumMap;
import java.util.Map;

/**
 * 每个框：{@link #beginFrame()},任何数量的 {@link #request} (最高优先级的请求赢得),然后 {@link #apply()}.
 */
public final class UiCursor {
    /** 按优先级从低到高排列。 */
    public enum Shape {
        ARROW(0, null),
        CROSSHAIR(GLFW.GLFW_CROSSHAIR_CURSOR, null),
        MOVE(GLFW.GLFW_RESIZE_ALL_CURSOR, null),
        RESIZE_H(GLFW.GLFW_HRESIZE_CURSOR, null),
        RESIZE_V(GLFW.GLFW_VRESIZE_CURSOR, null),
        /** "\"对角 (左上/右下角角) 如果平台缺乏它，就会倒退。 */
        RESIZE_NWSE(GLFW.GLFW_RESIZE_NWSE_CURSOR, RESIZE_H),
        /** 方向为「/」的对角线，连接右上角和左下角。 */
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

    /** 返回正常箭头 (当屏幕关闭时打电话). */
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
