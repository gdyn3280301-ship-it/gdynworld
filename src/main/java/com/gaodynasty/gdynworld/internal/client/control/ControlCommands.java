package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.network.DigOrderPayload;
import com.gaodynasty.gdynworld.internal.network.DigSitePayload;
import com.gaodynasty.gdynworld.internal.network.NpcCommandPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/** Client side of orders: finds where the cursor points and sends orders for the selection. */
final class ControlCommands {
    private static final double PICK_RANGE = 256.0;

    private ControlCommands() {}

    /** The block surface under the cursor, or null if the cursor points at the sky. */
    @Nullable
    static Vec3 groundUnderCursor(double guiX, double guiY, int guiWidth, int guiHeight) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return null;
        }
        Vec3 start = ViewProjector.cameraPosition();
        Vec3 end = start.add(ViewProjector.rayDirection(guiX, guiY, guiWidth, guiHeight).scale(PICK_RANGE));
        HitResult hit = mc.level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.MISS ? null : hit.getLocation();
    }

    /** The block the cursor points at (the solid block itself, not the air in front), or null. */
    @Nullable
    static BlockPos blockUnderCursor(double guiX, double guiY, int guiWidth, int guiHeight) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return null;
        }
        Vec3 start = ViewProjector.cameraPosition();
        Vec3 end = start.add(ViewProjector.rayDirection(guiX, guiY, guiWidth, guiHeight).scale(PICK_RANGE));
        HitResult hit = mc.level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        return hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK ? block.getBlockPos() : null;
    }

    /** The block hit (with face) under the cursor, or null. */
    @Nullable
    static BlockHitResult hitUnderCursor(double guiX, double guiY, int guiWidth, int guiHeight) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return null;
        }
        Vec3 start = ViewProjector.cameraPosition();
        Vec3 end = start.add(ViewProjector.rayDirection(guiX, guiY, guiWidth, guiHeight).scale(PICK_RANGE));
        HitResult hit = mc.level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        return hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK ? block : null;
    }

    /** Orders the selection to break every block in the box (inclusive). */
    static void dig(BlockPos from, BlockPos to) {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new DigOrderPayload(DigOrderPayload.Mode.BOX, ids, from, to));
            bark("order_dig");
        }
    }

    /** Orders the selection to chain-mine the vein connected to this block. */
    static void digVein(BlockPos start) {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new DigOrderPayload(DigOrderPayload.Mode.VEIN, ids, start, start));
            bark("order_dig");
        }
    }

    /** The selected NPCs join an existing dig site. */
    static void joinSite(UUID site) {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new DigSitePayload(DigSitePayload.Action.JOIN, site, ids));
        }
    }

    /** The selected NPCs build / repair a building. */
    static void workOnBuilding(UUID building) {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new com.gaodynasty.gdynworld.internal.building.BuildingWorkPayload(building, ids));
            bark("order_build");
        }
    }

    /** Housing order for a building (selection moves in / one or all residents come out). */
    static void buildingAction(com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action action, UUID building, int index) {
        List<Integer> ids = action == com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.ENTER
                || action == com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.DEMOLISH ? selectionIds() : List.of();
        PacketDistributor.sendToServer(new com.gaodynasty.gdynworld.internal.building.BuildingActionPayload(action, building, ids, index));
        if (action == com.gaodynasty.gdynworld.internal.building.BuildingActionPayload.Action.ENTER) {
            bark("order_enter");
        }
    }

    /** Cancels a dig site (all its workers stop). */
    static void cancelSite(UUID site) {
        PacketDistributor.sendToServer(new DigSitePayload(DigSitePayload.Action.CANCEL, site, List.of()));
    }

    /** Orders the selection to walk to {@code target}. Returns false if nothing is selected. */
    /** Move that may dig through natural blocks and bridge on the way (Ctrl + right-click). */
    static void clearMove(Vec3 target) {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new NpcCommandPayload(NpcCommandPayload.Kind.CLEAR_MOVE, ids, target, -1, queued()));
            bark("order_move");
            ControlWorldMarkers.clearingPing(target);
        }
    }

    static boolean move(Vec3 target) {
        List<Integer> ids = selectionIds();
        if (ids.isEmpty()) {
            return false;
        }
        PacketDistributor.sendToServer(new NpcCommandPayload(NpcCommandPayload.Kind.MOVE, ids, target, -1, queued()));
        bark("order_move");
        ControlWorldMarkers.ping(target);
        return true;
    }

    /** Attack this unit (until it dies or the order is replaced). */
    static void attack(Entity target) {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new NpcCommandPayload(NpcCommandPayload.Kind.ATTACK, ids, target.position(), target.getId(), queued()));
            bark("order_attack");
            ControlWorldMarkers.attackPing(target.position());
        }
    }

    /** Attack-move: walk there, fighting enemies met on the way. */
    static void attackMove(Vec3 target) {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new NpcCommandPayload(NpcCommandPayload.Kind.ATTACK_MOVE, ids, target, -1, queued()));
            bark("order_attack");
            ControlWorldMarkers.attackPing(target);
        }
    }

    /** One selected unit acknowledges the order with a line. */
    static void bark(String event) {
        com.gaodynasty.gdynworld.internal.client.bark.Barks.order(ControlSelection.npcs(), event);
    }

    /** Shift held: the order waits in the units' queue instead of replacing what they do (RTS style). */
    private static boolean queued() {
        return net.minecraft.client.gui.screens.Screen.hasShiftDown();
    }

    /** Hold position: stay, attack only what comes into reach. */
    static void hold() {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new NpcCommandPayload(NpcCommandPayload.Kind.HOLD, ids, Vec3.ZERO, -1, queued()));
            bark("order_hold");
        }
    }

    static void stop() {
        List<Integer> ids = selectionIds();
        if (!ids.isEmpty()) {
            PacketDistributor.sendToServer(new NpcCommandPayload(NpcCommandPayload.Kind.STOP, ids, Vec3.ZERO));
        }
    }

    private static List<Integer> selectionIds() {
        List<Integer> ids = ControlSelection.ids();
        return ids.size() > NpcCommandPayload.MAX_NPCS ? ids.subList(0, NpcCommandPayload.MAX_NPCS) : ids;
    }
}
