package com.gaodynasty.gdynworld.internal.building;

import java.util.Locale;

/**
 * 谁可以安装一个建筑物，以及NPC是否建造它。仅仅添加：序号保存和同步。
 */
public enum BuildingCategory {
    /** 由玩家在控制模式中放置。NPC构建它块按方块。 */
    CONSTRUCTIBLE(true, true),
    /** 只有运营人员才会把它放在 (建筑法杖); */
    ADMIN(false, false),
    /** 来自世界产业 (e.g.中立贸易点);NPC可以修复它。 */
    NATURAL(false, false);

    private final boolean placeableByPlayers;
    private final boolean builtByNpcs;

    BuildingCategory(boolean placeableByPlayers, boolean builtByNpcs) {
        this.placeableByPlayers = placeableByPlayers;
        this.builtByNpcs = builtByNpcs;
    }

    public boolean placeableByPlayers() {
        return placeableByPlayers;
    }

    public boolean builtByNpcs() {
        return builtByNpcs;
    }

    public String translationKey() {
        return "building_category.gdynworld." + name().toLowerCase(Locale.ROOT);
    }

    public static BuildingCategory byId(int id) {
        BuildingCategory[] values = values();
        return id >= 0 && id < values.length ? values[id] : CONSTRUCTIBLE;
    }
}
