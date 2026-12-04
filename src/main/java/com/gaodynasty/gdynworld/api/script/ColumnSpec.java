package com.gaodynasty.gdynworld.api.script;

import org.jetbrains.annotations.Nullable;

/**
 * 一列的说明：存不存档、同不同步给客户端、在单位面板上怎么显示。
 * <pre>{@code
 * ColumnSpec.of().persistent().syncToClient().display("food", 0xFFE8A849, 20F, "stat.lordera_combat.hunger")
 * }</pre>
 */
public final class ColumnSpec {
    boolean persistent;
    boolean sync;
    @Nullable
    Display display;

    /** 单位面板上的一条：图标名（food / heart / mana / morale / …）、颜色、上限、名字的语言键。 */
    public record Display(String icon, int color, float max, String label) {}

    private ColumnSpec() {}

    public static ColumnSpec of() {
        return new ColumnSpec();
    }

    /** 跟着 NPC 存档（在场、入住、读档都不丢）。 */
    public ColumnSpec persistent() {
        persistent = true;
        return this;
    }

    /** 变了就同步给正在看这个 NPC 的玩家（数值列）。 */
    public ColumnSpec syncToClient() {
        sync = true;
        return this;
    }

    /** 在单位面板上显示成一条（自动同步）。 */
    public ColumnSpec display(String icon, int color, float max, String label) {
        display = new Display(icon, color, max, label);
        sync = true;
        return this;
    }

    public boolean isPersistent() {
        return persistent;
    }

    public boolean isSynced() {
        return sync;
    }

    @Nullable
    public Display display() {
        return display;
    }
}
