package com.gaodynasty.gdynworld.internal.client.control;

/**
 * Client state of attack orders (StarCraft style): {@link #armed} after A / the attack button —
 * the next left-click attacks the unit under the cursor (any unit: forced attack) or attack-moves
 * to the ground clicked. {@link #hoveredTarget} is the entity a click would attack (red frame).
 */
final class ControlAttack {
    static boolean armed;
    static int hoveredTarget = -1;

    private ControlAttack() {}

    static void toggle() {
        if (!ControlSelection.isEmpty()) {
            armed = !armed;
        }
    }
}
