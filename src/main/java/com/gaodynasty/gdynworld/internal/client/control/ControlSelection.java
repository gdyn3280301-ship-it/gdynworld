package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * NPCs currently selected in control mode (client side, by entity id, in selection order).
 * Shown as squares under their feet by {@link ControlWorldMarkers}.
 */
public final class ControlSelection {
    private static final Set<Integer> selected = new LinkedHashSet<>();
    /**
     * Selected buildings (StarCraft style: units and buildings are never selected together;
     * selecting one kind clears the other). {@link #isEmpty()} is about units only.
     */
    private static final Set<java.util.UUID> buildings = new LinkedHashSet<>();

    private ControlSelection() {}

    public static boolean hasBuildings() {
        return !buildings.isEmpty();
    }

    public static boolean isBuildingSelected(java.util.UUID id) {
        return buildings.contains(id);
    }

    /** Selects one building (units are deselected). */
    static void selectBuilding(java.util.UUID id) {
        selected.clear();
        buildings.clear();
        buildings.add(id);
    }

    /** Shift-click: adds a building (units are deselected). */
    static void addBuilding(java.util.UUID id) {
        selected.clear();
        buildings.add(id);
    }

    /** Selected buildings that still exist; drops the others. */
    public static List<com.gaodynasty.gdynworld.internal.building.ClientBuildings.View> buildingViews() {
        List<com.gaodynasty.gdynworld.internal.building.ClientBuildings.View> result = new ArrayList<>();
        buildings.removeIf(id -> com.gaodynasty.gdynworld.internal.building.ClientBuildings.building(id) == null);
        for (java.util.UUID id : buildings) {
            result.add(com.gaodynasty.gdynworld.internal.building.ClientBuildings.building(id));
        }
        return result;
    }

    public static boolean isSelected(Entity entity) {
        return !selected.isEmpty() && selected.contains(entity.getId());
    }

    public static boolean isEmpty() {
        return selected.isEmpty();
    }

    static void clear() {
        selected.clear();
        buildings.clear();
    }

    static void selectOnly(Entity entity) {
        selected.clear();
        buildings.clear();
        selected.add(entity.getId());
    }

    static void add(Entity entity) {
        buildings.clear();
        selected.add(entity.getId());
    }

    static int size() {
        return selected.size();
    }

    public static List<Integer> ids() {
        return List.copyOf(selected);
    }

    // ---- control groups (StarCraft style: Ctrl+N assigns, N recalls) ----

    private static final Map<Integer, List<Integer>> groups = new HashMap<>();

    static void assignGroup(int group) {
        groups.put(group, ids());
    }

    /** Replaces the selection with the group's members that still exist. Returns false if the group is empty. */
    static boolean recallGroup(int group) {
        List<Integer> members = groups.get(group);
        if (members == null || members.isEmpty()) {
            return false;
        }
        selected.clear();
        buildings.clear();
        selected.addAll(members);
        npcs(); // drops members that died or unloaded
        return !selected.isEmpty();
    }

    /** Average position of the selection, or null if nothing is selected. */
    @Nullable
    static Vec3 center() {
        List<GdynNpc> npcs = npcs();
        if (npcs.isEmpty()) {
            return null;
        }
        Vec3 sum = Vec3.ZERO;
        for (GdynNpc npc : npcs) {
            sum = sum.add(npc.position());
        }
        return sum.scale(1.0 / npcs.size());
    }

    /** Selected NPCs that still exist on this client; drops ids of dead or unloaded ones. */
    public static List<GdynNpc> npcs() {
        Minecraft mc = Minecraft.getInstance();
        List<GdynNpc> result = new ArrayList<>(selected.size());
        if (mc.level == null) {
            selected.clear();
            return result;
        }
        selected.removeIf(id -> !(mc.level.getEntity(id) instanceof GdynNpc npc) || !npc.isAlive());
        for (int id : selected) {
            result.add((GdynNpc) mc.level.getEntity(id));
        }
        return result;
    }
}
