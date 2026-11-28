package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The building under the cursor and what a right-click on it would do with the current selection.
 * Drawn as the building's outline in the action's colour plus a short label at the cursor, so an
 * order on a building always shows which building and what will happen.
 */
final class ControlBuildingHover {
    enum Action {
        /** No units selected: a click selects it. */
        SELECT(0xFFC7C7CC, null),
        ENTER(0xFF8BE08B, "enter"),
        FULL(0xFFFFB347, "full"),
        REPAIR(0xFF64B5FF, "repair"),
        DEMOLISH(0xFFFF6A5F, "demolish"),
        /** Units selected but nothing to do here (e.g. a finished building nobody can live in). */
        NONE(0xFFC7C7CC, null);

        final int color;
        @Nullable
        final String key;

        Action(int color, @Nullable String key) {
            this.color = color;
            this.key = key;
        }
    }

    @Nullable
    static ClientBuildings.View building;
    static Action action = Action.NONE;

    private ControlBuildingHover() {}

    static void clear() {
        building = null;
    }

    private static final long FLASH_MILLIS = 500;
    @Nullable
    private static ClientBuildings.View flashed;
    private static long flashStart;

    /** An order was given on this building: its outline pulses outward once (like a move ping). */
    static void flash(ClientBuildings.View view) {
        flashed = view;
        flashStart = net.minecraft.Util.getMillis();
    }

    @Nullable
    static ClientBuildings.View flashing() {
        if (flashed != null && net.minecraft.Util.getMillis() - flashStart > FLASH_MILLIS) {
            flashed = null;
        }
        return flashed;
    }

    static float flashProgress() {
        return Math.min(1.0F, (net.minecraft.Util.getMillis() - flashStart) / (float) FLASH_MILLIS);
    }

    static void update(@Nullable ClientBuildings.View view) {
        building = view;
        action = view != null ? decide(view) : Action.NONE;
    }

    /** What right-click does on this building with the current selection (and held modifiers). */
    static Action decide(ClientBuildings.View view) {
        if (ControlSelection.isEmpty()) {
            return Action.SELECT;
        }
        if (ControlModeKeys.isHeld(ControlModeKeys.DESTROY_MODIFIER)) {
            return Action.DEMOLISH;
        }
        var type = ClientBuildings.type(view.typeId());
        boolean home = type != null && type.housing() > 0 && view.activated() && !view.demolishing()
                && view.completeness() >= BuildingInstance.FUNCTIONAL_THRESHOLD;
        if (view.completeness() < 0.9999F && (!home || ControlModeKeys.isHeld(ControlModeKeys.BUILD_MODIFIER))) {
            return Action.REPAIR;
        }
        if (home) {
            return view.residents() < type.housing() ? Action.ENTER : Action.FULL;
        }
        return Action.NONE;
    }

    @Nullable
    static Component label() {
        if (building == null || action.key == null) {
            return null;
        }
        var type = ClientBuildings.type(building.typeId());
        int housing = type != null ? type.housing() : 0;
        return Component.translatable("gui." + GdynWorld.MOD_ID + ".building.hover." + action.key,
                building.residents(), housing, Math.round(building.completeness() * 100));
    }
}
