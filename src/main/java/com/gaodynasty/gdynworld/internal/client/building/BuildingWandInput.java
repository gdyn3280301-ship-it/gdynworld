package com.gaodynasty.gdynworld.internal.client.building;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.BuildingWand;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.gaodynasty.gdynworld.internal.building.WandActionPayload;
import com.gaodynasty.gdynworld.internal.building.WandActionPayload.Action;
import com.gaodynasty.gdynworld.internal.building.WandState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Turns mouse input into building-wand actions while the wand is held (and no screen is open).
 * Vanilla's attack / use / pick-block are cancelled for the wand, so it never breaks or uses
 * anything. Targets are picked up to {@link #REACH} blocks away.
 *
 * <pre>
 * Any mode:  Shift+Right = wand window · Side button (forward) = next mode · Middle = pick building
 * SELECT:    Left = corner 1 · Right = corner 2 · Ctrl+Left = clear · Ctrl+Scroll = grow/shrink toward you look
 * PLACE:     Right = place · Left / Ctrl+Left = next / previous building · Ctrl+Scroll = rotate · Shift+Scroll = up/down
 * EDIT:      Right or Middle = pick the building to edit · Ctrl+Left = drop it · edit actions in the window
 * </pre>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class BuildingWandInput {
    public static final double REACH = 64.0;

    private BuildingWandInput() {}

    private static void send(WandActionPayload payload) {
        PacketDistributor.sendToServer(payload);
    }

    /** Block under the crosshair within {@link #REACH}, or null. */
    @Nullable
    static BlockHitResult target() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return null;
        }
        HitResult hit = mc.player.pick(REACH, 1.0F, false);
        return hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK ? block : null;
    }

    /** Where a building would be placed for this hit (before the height offset). */
    static BlockPos placeOrigin(BlockHitResult hit) {
        Minecraft mc = Minecraft.getInstance();
        BlockPos clicked = hit.getBlockPos();
        return mc.level != null && mc.level.getBlockState(clicked).canBeReplaced() ? clicked : clicked.relative(hit.getDirection());
    }

    private static boolean active() {
        return Minecraft.getInstance().screen == null && BuildingWandClient.heldWand() != null;
    }

    @SubscribeEvent
    static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        ItemStack wand = BuildingWandClient.heldWand();
        if (wand == null || Minecraft.getInstance().screen != null) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        WandState s = BuildingWand.state(wand);
        BlockHitResult hit = target();
        boolean ctrl = Screen.hasControlDown();
        boolean shift = Screen.hasShiftDown();

        if (event.isUseItem() && shift) {
            BuildingWandClient.openScreen();
            return;
        }
        if (event.isPickBlock()) {
            if (hit != null) {
                send(new WandActionPayload(Action.PICK_AT, hit.getBlockPos()));
            }
            return;
        }
        switch (s.mode()) {
            case SELECT -> {
                if (event.isAttack() && ctrl) {
                    send(new WandActionPayload(Action.CLEAR_SELECTION));
                } else if (hit != null) {
                    send(new WandActionPayload(event.isAttack() ? Action.SET_POS1 : Action.SET_POS2, hit.getBlockPos()));
                }
            }
            case PLACE -> {
                if (event.isUseItem()) {
                    if (hit != null) {
                        send(new WandActionPayload(Action.PLACE, placeOrigin(hit)));
                    }
                } else {
                    cycleBuilding(s, ctrl ? -1 : 1);
                }
            }
            case EDIT -> {
                if (event.isAttack() && ctrl) {
                    send(new WandActionPayload(Action.CLEAR_TARGET));
                } else if (event.isUseItem() && hit != null) {
                    send(new WandActionPayload(Action.PICK_AT, hit.getBlockPos()));
                }
            }
        }
    }

    private static void cycleBuilding(WandState s, int step) {
        List<BuildingType> types = ClientBuildings.types();
        if (types.isEmpty()) {
            return;
        }
        int index = -1;
        for (int i = 0; i < types.size(); i++) {
            if (s.building().map(types.get(i).id()::equals).orElse(false)) {
                index = i;
            }
        }
        int next = Math.floorMod(index + step, types.size());
        send(new WandActionPayload(Action.SELECT_TYPE, types.get(next).id().toString(), 0));
    }

    /** Side button (forward / mouse 5) cycles the mode. */
    @SubscribeEvent
    static void onMouseButton(InputEvent.MouseButton.Pre event) {
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_5 || event.getAction() != GLFW.GLFW_PRESS || !active()) {
            return;
        }
        WandState s = BuildingWand.state(BuildingWandClient.heldWand());
        send(new WandActionPayload(Action.SET_MODE, s.mode().next().ordinal()));
        event.setCanceled(true);
    }

    /** Ctrl/Shift + scroll: grow/shrink the selection, or rotate / raise the placement. */
    @SubscribeEvent
    static void onScroll(InputEvent.MouseScrollingEvent event) {
        if (!active() || !(Screen.hasControlDown() || Screen.hasShiftDown())) {
            return;
        }
        event.setCanceled(true); // don't change the hotbar slot
        int step = event.getScrollDeltaY() > 0 ? 1 : -1;
        WandState s = BuildingWand.state(BuildingWandClient.heldWand());
        switch (s.mode()) {
            case SELECT -> {
                if (Screen.hasControlDown()) {
                    Vec3 look = Minecraft.getInstance().player.getLookAngle();
                    Direction side = Direction.getNearest(look.x, look.y, look.z);
                    send(new WandActionPayload(Action.EXPAND, step > 0 ? "+" : "-", side.get3DDataValue()));
                }
            }
            case PLACE -> send(new WandActionPayload(Screen.hasControlDown() ? Action.ROTATE : Action.OFFSET_Y, step));
            case EDIT -> { }
        }
    }
}
