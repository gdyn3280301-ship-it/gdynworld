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
 * 服务端从控制模式下放置建筑物：建筑物立即被宣布 (完全存在0) 并且其蓝图的块成为选定的NPC的建筑工地。封锁的格位 (路上固体地形) 拒绝放置。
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
        // 建造资格（科技、阵营条件……由规则脚本定），提交时复核
        var allowed = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.buildable(player, type);
        if (!allowed.isReady()) {
            com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player, allowed.reason().isEmpty() ? "fail.gdynworld.build_locked" : allowed.reason());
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
                com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player, "message.gdynworld.building_overlap");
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
                com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player, "message.gdynworld.building_blocked");
                return;
            }
            todo.put(e.getKey(), Dyeables.recolor(e.getValue(), color)); // 在分派颜色的彩色块
        }
        BuildingInstance building = new BuildingInstance(UUID.randomUUID(), type.id(), payload.origin(), rotation, player.getUUID(), bounds, 0.0F);
        buildings.add(building);

        List<GdynNpc> npcs = NpcCommands.commandable(player, payload.npcIds());
        if (todo.isEmpty() || npcs.isEmpty()) {
            return;
        }
        BuildOrder order = new BuildOrder(level, todo, building.id());
        WorkSites.get(level).add(order);
        com.gaodynasty.gdynworld.internal.npc.task.TaskManager.orderJoin(player, npcs, order, payload.origin());
    }

    /**
     * 选择的NPC在建筑物上工作：加入正在运行的建设现场，或为任何缺失 (未完成或损坏的) 开始一个。外来固体块所取的格位被遗弃 (报告).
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
        // 修 / 接着建：自己的、无主的、盟友的都行；别人的不行（要先占领）。
        var factions = com.gaodynasty.gdynworld.internal.faction.Factions.get(player.server);
        var rel = factions.relation(factions.ownerKey(player.getUUID()), building.ownerKey(factions));
        if (!player.hasPermissions(2) && !rel.friendly() && rel != com.gaodynasty.gdynworld.api.script.Relation.NONE) {
            com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player, "fail.gdynworld.not_your_building");
            return;
        }
        WorkSites sites = WorkSites.get(level);
        for (var site : sites.all()) {
            if (site instanceof BuildOrder existing && building.id().equals(existing.building()) && !existing.isFinished()) {
                com.gaodynasty.gdynworld.internal.npc.task.TaskManager.orderJoin(player, npcs, existing, building.origin());
                return;
            }
        }
        BuildingType type = BuildingTypes.get(player.server).get(building.typeId());
        StructureTemplate template = type != null ? Blueprints.get(level, type.structure()) : null;
        if (template == null) {
            return;
        }
        Map<BlockPos, BlockState> todo = new LinkedHashMap<>();
        net.minecraft.world.item.DyeColor color = building.faction(com.gaodynasty.gdynworld.internal.faction.Factions.get(player.server));
        int blocked = 0;
        for (Map.Entry<BlockPos, BlockState> e : BuildingUpgrades.shape(level, building, targets(template, building.origin(), building.rotation())).entrySet()) {
            if (!level.isLoaded(e.getKey())) {
                continue;
            }
            BlockState current = level.getBlockState(e.getKey());
            if (com.gaodynasty.gdynworld.internal.building.Dyeables.matches(current, e.getValue())) {
                continue;
            }
            if (current.canBeReplaced() || !current.hasBlockEntity() && current.getDestroySpeed(level, e.getKey()) >= 0.0F) {
                todo.put(e.getKey(), Dyeables.recolor(e.getValue(), color)); // 由建造者替换放错的方块。
            } else {
                blocked++;
            }
        }
        if (blocked > 0) {
            player.displayClientMessage(Component.translatable("message.gdynworld.building_cells_blocked", blocked), false);
        }
        if (todo.isEmpty()) {
            com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player,
                    blocked == 0 ? "message.gdynworld.building_complete" : "fail.gdynworld.build_all_blocked");
            return;
        }
        BuildOrder order = new BuildOrder(level, todo, building.id());
        sites.add(order);
        com.gaodynasty.gdynworld.internal.npc.task.TaskManager.orderJoin(player, npcs, order, building.origin());
    }

    /**
     * 这座建筑的修理工地：已经在修就返回那个，否则把缺的 / 错的格子做成一个新工地（交给调度派来的建筑工）。没什么可修的返回 null。
     */
    @org.jetbrains.annotations.Nullable
    public static BuildOrder repairOrder(ServerLevel level, BuildingInstance building) {
        WorkSites sites = WorkSites.get(level);
        for (var site : sites.all()) {
            if (site instanceof BuildOrder existing && building.id().equals(existing.building()) && !existing.isFinished()) {
                return existing;
            }
        }
        BuildingType type = BuildingTypes.get(level.getServer()).get(building.typeId());
        StructureTemplate template = type != null ? Blueprints.get(level, type.structure()) : null;
        if (template == null) {
            return null;
        }
        Map<BlockPos, BlockState> todo = new LinkedHashMap<>();
        net.minecraft.world.item.DyeColor color = building.faction(com.gaodynasty.gdynworld.internal.faction.Factions.get(level.getServer()));
        for (Map.Entry<BlockPos, BlockState> e : BuildingUpgrades.shape(level, building, targets(template, building.origin(), building.rotation())).entrySet()) {
            if (!level.isLoaded(e.getKey())) {
                continue;
            }
            BlockState current = level.getBlockState(e.getKey());
            if (Dyeables.matches(current, e.getValue())) {
                continue;
            }
            if (current.canBeReplaced() || !current.hasBlockEntity() && current.getDestroySpeed(level, e.getKey()) >= 0.0F) {
                todo.put(e.getKey(), Dyeables.recolor(e.getValue(), color));
            }
        }
        if (todo.isEmpty()) {
            return null;
        }
        BuildOrder order = new BuildOrder(level, todo, building.id());
        sites.add(order);
        return order;
    }

    /** 告诉玩家建造者不需要什么材料。 */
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
