package com.gaodynasty.gdynworld.internal.npc.ai.path;

/**
 * 一个 NPC对世界所能做的事情 (由它执行的指令所设定).安全规则不论是什么政策都适用：只有自然方块被挖掘，只有廉价方块被放置，从来没有进入建筑物，从来没有在液体旁边，从来没有 方块实体。
 */
public enum PathPolicy {
    /** 普通的原版在走动。 */
    NONE(false, false),
    /** 可以弥合空隙，跳起 (放置方块),而不是挖掘。 */
    BRIDGE(false, true),
    /** 允许挖开障碍并放置方块，供工人前往工地时使用。 */
    DIG_AND_BRIDGE(true, true);

    public final boolean dig;
    public final boolean place;

    PathPolicy(boolean dig, boolean place) {
        this.dig = dig;
        this.place = place;
    }
}
