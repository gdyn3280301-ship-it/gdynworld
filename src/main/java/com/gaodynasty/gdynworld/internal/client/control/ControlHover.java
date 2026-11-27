package com.gaodynasty.gdynworld.internal.client.control;

import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The NPC currently under the cursor in control mode (in the world, or via its portrait in the
 * command panel). Drawn with vanilla's glowing outline.
 */
public final class ControlHover {
    private static int hoveredId = -1;

    private ControlHover() {}

    public static boolean isHovered(Entity entity) {
        return hoveredId >= 0 && entity.getId() == hoveredId;
    }

    /** Entity id of the hovered NPC, or -1. */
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
