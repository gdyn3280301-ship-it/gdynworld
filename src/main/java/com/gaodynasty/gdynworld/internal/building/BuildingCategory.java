package com.gaodynasty.gdynworld.internal.building;

import java.util.Locale;

/**
 * Who may place a building and whether NPCs build it.
 * Append only: the ordinal is saved and synced.
 */
public enum BuildingCategory {
    /** Placed by players in control mode; NPCs build it block by block. */
    CONSTRUCTIBLE(true, true),
    /** Only ops place it (with the building wand); NPCs don't build it. */
    ADMIN(false, false),
    /** Comes from world generation (e.g. neutral trading posts); NPCs may repair it. */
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
