package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.network.NpcCommandPayload;
import com.gaodynasty.gdynworld.internal.npc.task.MoveTask;
import com.gaodynasty.gdynworld.internal.network.DigOrderPayload;
import com.gaodynasty.gdynworld.internal.npc.task.DigOrder;
import com.gaodynasty.gdynworld.internal.npc.task.DigTask;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSite;
import com.gaodynasty.gdynworld.internal.npc.task.BuildOrder;
import com.gaodynasty.gdynworld.internal.npc.task.BuildTask;
import com.gaodynasty.gdynworld.internal.npc.task.QuickBuild;
import com.gaodynasty.gdynworld.internal.network.BuildOrderPayload;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import com.gaodynasty.gdynworld.internal.npc.task.Veins;
import com.gaodynasty.gdynworld.internal.network.DigSitePayload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Server side of player orders. Orders become tasks, the same thing jobs will become.
 * <p>
 * Validation: the NPCs must exist in the player's dimension and be within command range.
 * TODO: once factions exist, also require the NPC to belong to the player's faction.
 */
public final class NpcCommands {
    public static final double COMMAND_RANGE = 512.0;
    /** Spacing between NPCs when a group is sent to one point. */
    private static final double FORMATION_SPACING = 1.4;

    private NpcCommands() {}

    /** Largest dig order (blocks in the box). */
    public static final int MAX_DIG_VOLUME = 4096;

    public static List<GdynNpc> commandable(ServerPlayer player, List<Integer> ids) {
        ServerLevel level = player.serverLevel();
        List<GdynNpc> npcs = new ArrayList<>();
        for (int id : ids) {
            Entity entity = level.getEntity(id);
            if (entity instanceof GdynNpc npc && npc.isAlive() && npc.distanceToSqr(player) < COMMAND_RANGE * COMMAND_RANGE) {
                npcs.add(npc);
            }
        }
        return npcs;
    }

    /**
     * Dig order: the blocks (a box, or the vein connected to a block) become one shared dig site
     * ({@link DigOrder}, registered in {@link WorkSites}); each NPC takes a {@link DigTask} on it.
     * Must be within command range and not too big.
     */
    public static void dig(DigOrderPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        List<GdynNpc> npcs = commandable(player, payload.npcIds());
        if (npcs.isEmpty() || Vec3.atCenterOf(payload.from()).distanceTo(player.position()) > COMMAND_RANGE) {
            return;
        }
        ServerLevel level = player.serverLevel();
        List<BlockPos> blocks = new ArrayList<>();
        switch (payload.mode()) {
            case BOX -> {
                BoundingBox box = BoundingBox.fromCorners(payload.from(), payload.to());
                long volume = (long) box.getXSpan() * box.getYSpan() * box.getZSpan();
                if (volume > MAX_DIG_VOLUME) {
                    player.displayClientMessage(Component.translatable("message.gdynworld.dig_too_big", MAX_DIG_VOLUME), true);
                    return;
                }
                for (BlockPos pos : BlockPos.betweenClosed(payload.from(), payload.to())) {
                    if (level.isLoaded(pos) && DigOrder.breakable(level, pos)) {
                        blocks.add(pos.immutable());
                    }
                }
            }
            case VEIN -> {
                if (level.isLoaded(payload.from())) {
                    blocks.addAll(Veins.collect(level, payload.from(), Veins.MAX_BLOCKS));
                }
            }
        }
        if (blocks.isEmpty()) {
            return;
        }
        DigOrder order = new DigOrder(level, blocks);
        WorkSites.get(level).add(order);
        npcs.forEach(npc -> npc.setTask(new DigTask(order)));
    }

    /**
     * Quick build with plain blocks (wall / floor-bridge / single). Uses the requested block, or the
     * block item the selected NPCs carry most of. Only empty cells are targeted.
     */
    public static void build(BuildOrderPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        List<GdynNpc> npcs = commandable(player, payload.npcIds());
        if (npcs.isEmpty() || Vec3.atCenterOf(payload.from()).distanceTo(player.position()) > COMMAND_RANGE) {
            return;
        }
        BlockItem material = material(payload.material(), npcs);
        if (material == null) {
            player.displayClientMessage(Component.translatable("message.gdynworld.build_no_material"), true);
            return;
        }
        ServerLevel level = player.serverLevel();
        BlockState state = material.getBlock().defaultBlockState();
        Map<BlockPos, BlockState> targets = new LinkedHashMap<>();
        for (BlockPos pos : QuickBuild.cells(payload.shape(), payload.from(), payload.to(), payload.height())) {
            if (level.isLoaded(pos) && level.getBlockState(pos).canBeReplaced()) {
                targets.put(pos, state);
            }
        }
        if (targets.isEmpty()) {
            return;
        }
        BuildOrder order = new BuildOrder(level, targets);
        WorkSites.get(level).add(order);
        npcs.forEach(npc -> npc.setTask(new BuildTask(order)));
    }

    /** The requested block item, or the one these NPCs carry most of; null if none. */
    @org.jetbrains.annotations.Nullable
    private static BlockItem material(String requested, List<GdynNpc> npcs) {
        if (!requested.isEmpty()) {
            ResourceLocation id = ResourceLocation.tryParse(requested);
            if (id != null && BuiltInRegistries.ITEM.get(id) instanceof BlockItem item) {
                return item;
            }
        }
        Map<Item, Integer> counts = new HashMap<>();
        for (GdynNpc npc : npcs) {
            for (int i = 0; i < npc.backpack().getSlots(); i++) {
                ItemStack stack = npc.backpack().getStackInSlot(i);
                if (stack.getItem() instanceof BlockItem) {
                    counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
                }
            }
        }
        return counts.entrySet().stream().max(Map.Entry.comparingByValue())
                .map(e -> (BlockItem) e.getKey()).orElse(null);
    }

    /** Join selected NPCs to an existing dig site, or cancel a site. */
    public static void digSite(DigSitePayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        WorkSites sites = WorkSites.get(player.serverLevel());
        WorkSite site = sites.get(payload.siteId());
        if (site == null) {
            return;
        }
        switch (payload.action()) {
            case JOIN -> commandable(player, payload.npcIds()).forEach(npc -> {
                if (npc.currentTask() == null || npc.currentTask().workSite() != site) {
                    npc.setTask(site.newTask());
                }
            });
            case CANCEL -> sites.cancel(payload.siteId());
        }
    }

    public static void handle(NpcCommandPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        List<GdynNpc> npcs = commandable(player, payload.npcIds());
        if (npcs.isEmpty()) {
            return;
        }

        switch (payload.kind()) {
            case MOVE -> {
                Vec3 target = payload.target();
                if (target.distanceToSqr(player.position()) > COMMAND_RANGE * COMMAND_RANGE) {
                    return;
                }
                move(npcs, target, payload.queued(), com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.BRIDGE);
            }
            case CLEAR_MOVE -> {
                Vec3 target = payload.target();
                if (target.distanceToSqr(player.position()) > COMMAND_RANGE * COMMAND_RANGE) {
                    return;
                }
                move(npcs, target, payload.queued(), com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.DIG_AND_BRIDGE);
            }
            case STOP -> npcs.forEach(npc -> npc.setTask(null));
            case HOLD -> npcs.forEach(npc -> order(npc, new com.gaodynasty.gdynworld.internal.npc.task.HoldTask(), payload.queued()));
            case ATTACK -> {
                if (player.serverLevel().getEntity(payload.entity()) instanceof net.minecraft.world.entity.LivingEntity target
                        && target.isAlive() && target.distanceToSqr(player) < COMMAND_RANGE * COMMAND_RANGE) {
                    npcs.forEach(npc -> {
                        if (npc != target) {
                            order(npc, new com.gaodynasty.gdynworld.internal.npc.task.AttackTask(target, false), payload.queued());
                        }
                    });
                }
            }
            case ATTACK_MOVE -> {
                Vec3 target = payload.target();
                if (target.distanceToSqr(player.position()) <= COMMAND_RANGE * COMMAND_RANGE) {
                    npcs.forEach(npc -> order(npc, new com.gaodynasty.gdynworld.internal.npc.task.AttackMoveTask(target), payload.queued()));
                }
            }
        }
    }

    /**
     * Sends a group to one point, spread over a square grid so they don't fight for the same
     * block. Closer NPCs take the spots nearer the target.
     */
    private static void move(List<GdynNpc> npcs, Vec3 target, boolean queued, com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy) {
        npcs.sort(Comparator.comparingDouble(npc -> npc.distanceToSqr(target)));
        List<Vec3> spots = formation(target, npcs.size());
        for (int i = 0; i < npcs.size(); i++) {
            order(npcs.get(i), new MoveTask(spots.get(i), policy), queued);
        }
    }

    /** An order replaces what the NPC is doing, or (Shift) waits in its queue. */
    private static void order(GdynNpc npc, com.gaodynasty.gdynworld.internal.npc.task.NpcTask task, boolean queued) {
        if (queued) {
            npc.queueTask(task);
        } else {
            npc.setTask(task);
        }
    }

    /** Grid offsets around the target, nearest first. */
    private static List<Vec3> formation(Vec3 center, int count) {
        List<Vec3> spots = new ArrayList<>(count);
        int side = (int) Math.ceil(Math.sqrt(count));
        double start = -(side - 1) / 2.0;
        for (int row = 0; row < side; row++) {
            for (int col = 0; col < side; col++) {
                spots.add(center.add((start + col) * FORMATION_SPACING, 0.0, (start + row) * FORMATION_SPACING));
            }
        }
        spots.sort(Comparator.comparingDouble(p -> p.distanceToSqr(center)));
        return spots.subList(0, count);
    }
}
