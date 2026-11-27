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

    private ControlSelection() {}

    public static boolean isSelected(Entity entity) {
        return !selected.isEmpty() && selected.contains(entity.getId());
    }

    public static boolean isEmpty() {
        return selected.isEmpty();
    }

    static void clear() {
        selected.clear();
    }

    static void selectOnly(Entity entity) {
        selected.clear();
        selected.add(entity.getId());
    }

    static void add(Entity entity) {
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
