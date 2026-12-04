package com.gaodynasty.gdynworld.internal.client.control;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 挖掘输入的客户端状态（光标下的方块、正在拖的框、光标下的工地）。只是数据：怎么画由内置客户端脚本 core:BasicCommands 决定。
 * 提交后的工地来自服务端同步（{@code ClientWorkSites}），工地结束时自然消失。
 */
public final class ControlDigMarks {
    /** 挖掘模式下光标下的方块。 */
    @Nullable
    static BlockPos hovered;
    /** 正在拖的框。 */
    @Nullable
    static BoundingBox dragging;
    /** 光标下的挖掘工地（高亮；Ctrl 左键加入，Ctrl+Shift 右键取消）。 */
    @Nullable
    static UUID hoveredSite;

    private ControlDigMarks() {}

    static void clearTransient() {
        hovered = null;
        dragging = null;
        hoveredSite = null;
    }

    @Nullable
    public static BlockPos hovered() {
        return hovered;
    }

    @Nullable
    public static BoundingBox dragging() {
        return dragging;
    }

    @Nullable
    public static UUID hoveredSite() {
        return hoveredSite;
    }
}
