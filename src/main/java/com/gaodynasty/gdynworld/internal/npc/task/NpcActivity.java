package com.gaodynasty.gdynworld.internal.npc.task;

/** 粗糙的"它在做什么"状态，同步到客户端为UI. 仅追加(普通语是同步的)。 */
public enum NpcActivity {
    IDLE,
    MOVING,
    DIGGING,
    BUILDING,
    ATTACKING,
    /** 通过 (Ctrl+右键) 进行挖掘。 */
    CLEARING;

    public String translationKey() {
        return "gui.gdynworld.activity." + name().toLowerCase(java.util.Locale.ROOT);
    }

    public static NpcActivity byId(int id) {
        NpcActivity[] values = values();
        return id >= 0 && id < values.length ? values[id] : IDLE;
    }
}
