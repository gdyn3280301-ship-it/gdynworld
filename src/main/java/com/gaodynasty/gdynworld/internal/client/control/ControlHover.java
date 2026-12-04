package com.gaodynasty.gdynworld.internal.client.control;

import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * NPC 目前在控制模式下(在世界上，或者通过它在指令面板中的肖像)。 绘制时带有原版发光的轮廓。
 */
public final class ControlHover {
    private static int hoveredId = -1;

    private ControlHover() {}

    public static boolean isHovered(Entity entity) {
        return hoveredId >= 0 && entity.getId() == hoveredId;
    }

    /** 悬浮的 NPC或 -1的实体ID. */
    public static int id() {
        return hoveredId;
    }

    static void set(@Nullable Entity entity) {
        hoveredId = entity != null ? entity.getId() : -1;
    }

    static void setId(int id) {
        hoveredId = id;
    }

    static void clear() {
        hoveredId = -1;
    }
}
