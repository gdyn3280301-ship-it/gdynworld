package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import com.gaodynasty.gdynworld.internal.npc.task.BuildOrder;
import com.gaodynasty.gdynworld.internal.npc.task.BuildTask;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server side of placing a building from control mode: the building is declared right away
 * (exists with completeness 0) and its blueprint's blocks become a build work site for the
 * selected NPCs. Blocked cells (solid terrain in the way) refuse the placement.
 */
public final class BuildingPlacement {
    private BuildingPlacement() {}

    public static Map<BlockPos, BlockState> targets(StructureTemplate template, BlockPos origin, Rotation rotation) {
        Map<BlockPos, BlockState> out = new LinkedHashMap<>();
        if (template.palettes.isEmpty()) {
            return out;
        }
        StructurePlaceSettings settings = Blueprints.settings(rotation);
        for (StructureTemplate.StructureBlockInfo info : template.palettes.get(0).blocks()) {
            if (info.state().isAir() || BlueprintCells.isSecondary(info.state())) {
                continue;
            }
            BlockPos pos = origin.offset(StructureTemplate.calculateRelativePosition(settings, info.pos()));
            out.put(pos, info.state().mirror(Mirror.NONE).rotate(rotation));
        }
        return out;
    }

    public static void declare(DeclareBuildingPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        BuildingType type = BuildingTypes.get(player.server).get(payload.typeId());
        if (type == null || !type.category().placeableByPlayers()
                || Vec3.atCenterOf(payload.origin()).distanceTo(player.position()) > NpcCommands.COMMAND_RANGE) {
            return;
        }
        StructureTemplate template = Blueprints.get(level, type.structure());
        if (template == null) {
            return;
        }
        Rotation rotation = Rotation.values()[Math.floorMod(payload.rotation(), 4)];
        BoundingBox bounds = Blueprints.bounds(template, payload.origin(), rotation);
        BuildingManager buildings = BuildingManager.get(level);
        for (BuildingInstance other : buildings.all()) {
            if (other.bounds().intersects(bounds)) {
                player.displayClientMessage(Component.translatable("message.gdynworld.building_overlap"), true);
                return;
            }
        }
        Map<BlockPos, BlockState> targets = targets(template, payload.origin(), rotation);
        Map<BlockPos, BlockState> todo = new LinkedHashMap<>();
        net.minecraft.world.item.DyeColor color = com.gaodynasty.gdynworld.internal.faction.Factions.get(player.server).of(player.getUUID());
        for (Map.Entry<BlockPos, BlockState> e : targets.entrySet()) {
            BlockState current = level.getBlockState(e.getKey());
            if (com.gaodynasty.gdynworld.internal.building.Dyeables.matches(current, e.getValue())) {
                continue;
            }
            if (!level.isLoaded(e.getKey()) || !current.canBeReplaced()) {
                player.displayClientMessage(Component.translatable("message.gdynworld.building_blocked"), true);
                return;
            }
            todo.put(e.getKey(), Dyeables.recolor(e.getValue(), color)); // coloured blocks in the faction colour
        }
        BuildingInstance building = new BuildingInstance(UUID.randomUUID(), type.id(), payload.origin(), rotation, player.getUUID(), bounds, 0.0F);
        buildings.add(building);

        List<GdynNpc> npcs = NpcCommands.commandable(player, payload.npcIds());
        if (todo.isEmpty() || npcs.isEmpty()) {
            return;
        }
        BuildOrder order = new BuildOrder(level, todo, building.id());
        WorkSites.get(level).add(order);
        npcs.forEach(npc -> npc.setTask(new BuildTask(order)));
    }

    /**
     * Selected NPCs work on a building: join its running build site, or start one for whatever is
     * missing (unfinished or damaged). Cells taken by foreign solid blocks are left out (reported).
     */
    public static void work(BuildingWorkPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        BuildingInstance building = BuildingManager.get(level).get(payload.buildingId());
        List<GdynNpc> npcs = NpcCommands.commandable(player, payload.npcIds());
        if (building == null || npcs.isEmpty()) {
            return;
        }
        WorkSites sites = WorkSites.get(level);
        for (var site : sites.all()) {
            if (site instanceof BuildOrder existing && building.id().equals(existing.building()) && !existing.isFinished()) {
                npcs.forEach(npc -> {
                    if (npc.currentTask() == null || npc.currentTask().workSite() != existing) {
                        npc.setTask(new BuildTask(existing));
                    }
                });
                return;
            }
        }
        BuildingType type = BuildingTypes.get(player.server).get(building.typeId());
        StructureTemplate template = type != null ? Blueprints.get(level, type.structure()) : null;
        if (template == null) {
            return;
        }
        Map<BlockPos, BlockState> todo = new LinkedHashMap<>();
        net.minecraft.world.item.DyeColor color = com.gaodynasty.gdynworld.internal.faction.Factions.get(player.server).of(building.owner());
        int blocked = 0;
        for (Map.Entry<BlockPos, BlockState> e : targets(template, building.origin(), building.rotation()).entrySet()) {
            if (!level.isLoaded(e.getKey())) {
                continue;
            }
            BlockState current = level.getBlockState(e.getKey());
            if (com.gaodynasty.gdynworld.internal.building.Dyeables.matches(current, e.getValue())) {
                continue;
            }
            if (current.canBeReplaced() || !current.hasBlockEntity() && current.getDestroySpeed(level, e.getKey()) >= 0.0F) {
                todo.put(e.getKey(), Dyeables.recolor(e.getValue(), color)); // wrong blocks are swapped by the builders
            } else {
                blocked++;
            }
        }
        if (blocked > 0) {
            player.displayClientMessage(Component.translatable("message.gdynworld.building_cells_blocked", blocked), false);
        }
        if (todo.isEmpty()) {
            if (blocked == 0) {
                player.displayClientMessage(Component.translatable("message.gdynworld.building_complete"), true);
            }
            return;
        }
        BuildOrder order = new BuildOrder(level, todo, building.id());
        sites.add(order);
        npcs.forEach(npc -> npc.setTask(new BuildTask(order)));
    }

    /** Tells the player which materials the builders don't carry enough of. */
    private static void reportMissing(ServerPlayer player, Map<BlockPos, BlockState> todo, List<GdynNpc> npcs) {
        Map<Item, Integer> need = new LinkedHashMap<>();
        todo.values().forEach(s -> need.merge(s.getBlock().asItem(), 1, Integer::sum));
        Map<Item, Integer> have = new HashMap<>();
        for (GdynNpc npc : npcs) {
            for (int i = 0; i < npc.backpack().getSlots(); i++) {
                var stack = npc.backpack().getStackInSlot(i);
                if (!stack.isEmpty()) {
                    have.merge(stack.getItem(), stack.getCount(), Integer::sum);
                }
            }
        }
        Component list = null;
        for (Map.Entry<Item, Integer> e : need.entrySet()) {
            int missing = e.getValue() - have.getOrDefault(e.getKey(), 0);
            if (missing <= 0) {
                continue;
            }
            Component part = Component.empty().append(e.getKey().getDescription()).append(" ×" + missing);
            list = list == null ? part : Component.empty().append(list).append(", ").append(part);
        }
        if (list != null) {
            player.displayClientMessage(Component.translatable("message.gdynworld.building_missing", list), false);
        }
    }
}
