package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.npc.task.Veins;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Client-side, transient dig marks (what the cursor is about to do). Ordered sites themselves come
 * from the server ({@code ClientWorkSites}), so they vanish exactly when the real site ends.
 */
public final class ControlDigMarks {
    /** Block under the cursor in dig mode. */
    @Nullable
    static BlockPos hovered;
    /** Box being dragged. */
    @Nullable
    static BoundingBox dragging;
    /** Vein that a chain-mine click would take. */
    static List<BlockPos> vein = List.of();
    /** Dig site under the cursor (highlighted; right-click joins, destroy+right-click cancels). */
    @Nullable
    static UUID hoveredSite;

    @Nullable
    private static BlockPos veinFor;

    private ControlDigMarks() {}

    static void clearTransient() {
        hovered = null;
        dragging = null;
        vein = List.of();
        veinFor = null;
        hoveredSite = null;
    }

    /** Vein preview for a block, recomputed only when the block changes. */
    static void previewVein(@Nullable BlockPos start) {
        if (start == null) {
            vein = List.of();
            veinFor = null;
            return;
        }
        if (!start.equals(veinFor) && Minecraft.getInstance().level != null) {
            vein = Veins.collect(Minecraft.getInstance().level, start, Veins.MAX_BLOCKS);
            veinFor = start;
        }
    }
}
