package com.gaodynasty.gdynworld.api.script;

/** 技能要玩家选什么目标（点了技能之后进入瞄准，左键确认，右键 / Esc 取消）。 */
public enum TargetType {
    /** 不用选，点了就放。 */
    NONE,
    /** 地上一个点。点在建筑上时取这座建筑的入口。 */
    POINT,
    /** 一个单位（任何活着的生物，包括 NPC、玩家）。 */
    UNIT,
    /** 一座建筑。 */
    BUILDING,
    /** 建筑或者地点都行：点在建筑上就是那座建筑（位置是入口），点在空地上就是那个点。 */
    BUILDING_OR_POINT,
    /** 一个区块。 */
    CHUNK;

    public boolean needsAim() {
        return this != NONE;
    }
}
