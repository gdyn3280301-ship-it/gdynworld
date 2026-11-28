package com.gaodynasty.gdynworld.internal.npc.task;

/** Coarse "what is it doing" state, synced to clients for the UI. Append only (ordinal is synced). */
public enum NpcActivity {
    IDLE,
    MOVING,
    DIGGING,
    BUILDING,
    ATTACKING,
    HOLDING,
    /** Moving with leave to dig / bridge through (Ctrl + right-click). */
    CLEARING;

    public String translationKey() {
        return "gui.gdynworld.activity." + name().toLowerCase(java.util.Locale.ROOT);
    }

    public static NpcActivity byId(int id) {
        NpcActivity[] values = values();
        return id >= 0 && id < values.length ? values[id] : IDLE;
    }
}
