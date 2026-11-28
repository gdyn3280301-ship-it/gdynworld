package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.lwjgl.glfw.GLFW;

/**
 * All GdynWorld key bindings. They show up under their own "GdynWorld" category in
 * Options → Controls → Key Binds and can be rebound to any mouse button or key (with
 * Ctrl/Shift/Alt modifiers).
 * <p>
 * Bindings used inside control mode live in their own conflict context, so they never clash
 * with vanilla keys (e.g. select on the left mouse button, groups on 1-9).
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ControlModeKeys {
    public static final String CATEGORY = "key.categories." + GdynWorld.MOD_ID;

    /** Active only while a control-mode screen is open; conflicts only with itself. */
    public static final IKeyConflictContext CONTROL_MODE_CONTEXT = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            return Minecraft.getInstance().screen instanceof ControlLayer;
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this;
        }
    };

    /** Enter / leave control mode. Default: mouse side button (button 4, usually "back"). */
    public static final KeyMapping TOGGLE = new KeyMapping(
            key("control_mode"), InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_4, CATEGORY);

    // Camera & selection
    public static final KeyMapping SELECT = controlKey("select", InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_LEFT);
    public static final KeyMapping PAN = controlKey("pan", InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_MIDDLE);
    public static final KeyMapping ROTATE = controlKey("rotate", InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_RIGHT);
    public static final KeyMapping TOP_DOWN = controlKey("top_down", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V);
    /** Select every NPC visible on screen. */
    public static final KeyMapping SELECT_ALL_ON_SCREEN = new KeyMapping(key("select_all_on_screen"), CONTROL_MODE_CONTEXT,
            KeyModifier.CONTROL, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_A, CATEGORY);
    /** Move the camera to the selection. */
    public static final KeyMapping CENTER_SELECTION = controlKey("center_selection", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_SPACE);

    // Orders
    /** Arms a move order: the next select-click picks the destination. */
    public static final KeyMapping MOVE = controlKey("move", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M);
    public static final KeyMapping STOP = controlKey("stop", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_S);

    // Action modifiers: held together with a click/drag (combinations; Ctrl+A and Ctrl+1-9 still select/group).
    /** Destroy: hold + left-click a block or drag a box = break those blocks with the selected NPCs. */
    public static final KeyMapping DESTROY_MODIFIER = controlKey("destroy_modifier", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_CONTROL);
    /** Build: hold + click (building placement; coming next). */
    public static final KeyMapping BUILD_MODIFIER = controlKey("build_modifier", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT);

    // Windows
    // The inventory window uses vanilla's own inventory key (whatever the player bound it to).
    public static final KeyMapping UNITS_WINDOW = controlKey("units_window", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U);
    /** Collapse/expand the window under the cursor. */
    public static final KeyMapping WINDOW_COLLAPSE = controlKey("window_collapse", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_X);
    /** Building list (pick a building to place). */
    public static final KeyMapping BUILDINGS = controlKey("buildings", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_C);
    /** Chunk view: territory grid on the ground, click a chunk for its details. */
    public static final KeyMapping CHUNK_VIEW = controlKey("chunk_view", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_N);
    /** Reset the window under the cursor to its initial position and size. */
    public static final KeyMapping WINDOW_RESET = controlKey("window_reset", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z);
    /** Opens the detail window (equipment + backpack) of the single selected NPC. */
    public static final KeyMapping NPC_DETAIL = controlKey("npc_detail", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_I);
    /** With buildings selected: they stop being buildings (blocks stay). */
    public static final KeyMapping ABANDON_BUILDING = controlKey("abandon_building", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_DELETE);
    /** Attack: then click a unit (forced attack) or the ground (attack-move). */
    public static final KeyMapping ATTACK = controlKey("attack", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_A);
    /** Hold position. */
    public static final KeyMapping HOLD = controlKey("hold", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H);
    /** With buildings selected: residents come out. */
    public static final KeyMapping EVICT_ALL = controlKey("evict_all", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_O);
    /** With buildings selected: their residents take them down. */
    public static final KeyMapping DEMOLISH = controlKey("demolish", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_D);

    /** Held together with a skill slot key to cast that skill (the second mouse side button by default). */
    public static final KeyMapping SKILL_MODIFIER = controlKey("skill_modifier", InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_5);
    /** Skill slots 1-6 of the unit panel (pressed while holding {@link #SKILL_MODIFIER}). */
    public static final KeyMapping[] SKILLS = {
            controlKey("skill_1", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_1),
            controlKey("skill_2", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_2),
            controlKey("skill_3", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_3),
            controlKey("skill_4", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_4),
            controlKey("skill_5", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_5),
            controlKey("skill_6", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_6)};

    /** Control groups: press to recall (twice quickly = also move the camera there), Ctrl+key to assign. */
    public static final KeyMapping[] GROUPS = new KeyMapping[9];

    static {
        for (int i = 0; i < GROUPS.length; i++) {
            GROUPS[i] = new KeyMapping(key("group_" + (i + 1)), CONTROL_MODE_CONTEXT, InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_1 + i, CATEGORY);
        }
    }

    private ControlModeKeys() {}

    private static String key(String name) {
        return "key." + GdynWorld.MOD_ID + "." + name;
    }

    private static KeyMapping controlKey(String name, InputConstants.Type type, int code) {
        return new KeyMapping(key(name), CONTROL_MODE_CONTEXT, type, code, CATEGORY);
    }

    /** True if this mouse button is the binding. Needed because bindings don't receive input while a screen is open. */
    static boolean matchesMouse(KeyMapping mapping, int button) {
        return !mapping.isUnbound() && mapping.matchesMouse(button);
    }

    /** Keyboard match including the binding's modifier (Ctrl/Shift/Alt) and context. */
    static boolean matchesKey(KeyMapping mapping, int keyCode, int scanCode) {
        return !mapping.isUnbound() && mapping.isActiveAndMatches(InputConstants.getKey(keyCode, scanCode));
    }

    /** Same physical key as the binding, ignoring modifiers (used for Ctrl+group assignment). */
    static boolean sameKey(KeyMapping mapping, int keyCode, int scanCode) {
        return !mapping.isUnbound() && mapping.getKey().equals(InputConstants.getKey(keyCode, scanCode));
    }

    /** Polls the physical button/key state, whether it is bound to the mouse or the keyboard. */
    static boolean isHeld(KeyMapping mapping) {
        if (mapping.isUnbound()) {
            return false;
        }
        InputConstants.Key key = mapping.getKey();
        long window = Minecraft.getInstance().getWindow().getWindow();
        if (key.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS;
        }
        return InputConstants.isKeyDown(window, key.getValue());
    }

    @SubscribeEvent
    static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE);
        event.register(SELECT);
        event.register(PAN);
        event.register(ROTATE);
        event.register(TOP_DOWN);
        event.register(SELECT_ALL_ON_SCREEN);
        event.register(CENTER_SELECTION);
        event.register(MOVE);
        event.register(STOP);
        event.register(DESTROY_MODIFIER);
        event.register(BUILD_MODIFIER);
        event.register(UNITS_WINDOW);
        event.register(WINDOW_COLLAPSE);
        event.register(WINDOW_RESET);
        event.register(NPC_DETAIL);
        event.register(ABANDON_BUILDING);
        event.register(BUILDINGS);
        event.register(CHUNK_VIEW);
        event.register(EVICT_ALL);
        event.register(ATTACK);
        event.register(HOLD);
        event.register(DEMOLISH);
        event.register(SKILL_MODIFIER);
        for (KeyMapping skill : SKILLS) {
            event.register(skill);
        }
        for (KeyMapping group : GROUPS) {
            event.register(group);
        }
    }
}
