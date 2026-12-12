package com.gaodynasty.gdynworld.internal.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BlueprintCells;
import com.gaodynasty.gdynworld.internal.building.Blueprints;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.BuildingPlacement;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.BuildingTypes;
import com.gaodynasty.gdynworld.internal.building.Dyeables;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.network.FailPayload;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 控制模式的 OP 操作（按住 Q + 键）。只有 OP 能用（这里再查一遍权限）。大部分操作能撤回（Q+Z，每个玩家最多 20 步）。
 * {@code npcIds} / {@code buildings} / {@code players} 是选中的，{@code pos} 是光标下的地面点，{@code arg} 是额外参数（改阵营时是颜色序号，-1 = 无阵营）。
 */
public record OpPayload(Action action, List<Integer> npcIds, List<UUID> buildings, List<Integer> players, Vec3 pos, int arg)
        implements CustomPacketPayload {
    public enum Action { GATHER, TELEPORT, TELEPORT_SELF, COPY, PASTE, UNDO, FACTION, SPAWN, HEAL, INSTANT_BUILD, INSTANT_DEMOLISH, DELETE,
        CLEAR_EMPTY, RULE_SCRIPTS, UNIT_SCRIPTS, PAUSE, NPC_LIBRARY, KILL_NPCS, KILL_ITEMS, CHUNK_SCRIPTS }

    public static final Type<OpPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "op"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OpPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeEnum(p.action);
                buf.writeVarInt(p.npcIds.size());
                p.npcIds.forEach(buf::writeVarInt);
                buf.writeVarInt(p.buildings.size());
                p.buildings.forEach(buf::writeUUID);
                buf.writeVarInt(p.players.size());
                p.players.forEach(buf::writeVarInt);
                buf.writeDouble(p.pos.x);
                buf.writeDouble(p.pos.y);
                buf.writeDouble(p.pos.z);
                buf.writeVarInt(p.arg);
            },
            buf -> {
                Action action = buf.readEnum(Action.class);
                List<Integer> ids = readInts(buf);
                int n = Math.min(buf.readVarInt(), 256);
                List<UUID> bs = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    bs.add(buf.readUUID());
                }
                List<Integer> ps = readInts(buf);
                return new OpPayload(action, ids, bs, ps, new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readVarInt());
            });

    private static List<Integer> readInts(RegistryFriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 256);
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(buf.readVarInt());
        }
        return out;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    // ---- 撤回 ----

    private static final int MAX_UNDO = 20;
    private static final Map<UUID, Deque<Runnable>> UNDO = new HashMap<>();
    /** 复制的东西：NPC 的存档数据（位置相对于它们的中心）或者一种建筑。 */
    private record Clipboard(List<CompoundTag> npcs, List<Vec3> offsets, ResourceLocation buildingType, Rotation rotation) {}
    private static final Map<UUID, Clipboard> CLIPBOARD = new HashMap<>();

    private static void pushUndo(ServerPlayer player, Runnable undo) {
        Deque<Runnable> stack = UNDO.computeIfAbsent(player.getUUID(), k -> new ArrayDeque<>());
        stack.push(undo);
        while (stack.size() > MAX_UNDO) {
            stack.pollLast();
        }
    }

    private static void done(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args).withColor(0xFFD60A), true);
    }

    public static void handle(OpPayload p, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        if (!player.hasPermissions(2)) {
            FailPayload.toPlayer(player, "message.gdynworld.ops_only");
            return;
        }
        ServerLevel level = player.serverLevel();
        List<GdynNpc> npcs = new ArrayList<>();
        for (int id : p.npcIds()) {
            if (level.getEntity(id) instanceof GdynNpc npc && npc.isAlive()) {
                npcs.add(npc);
            }
        }
        List<BuildingInstance> buildings = new ArrayList<>();
        for (UUID id : p.buildings()) {
            BuildingInstance b = BuildingManager.get(level).get(id);
            if (b != null) {
                buildings.add(b);
            }
        }
        List<ServerPlayer> players = new ArrayList<>();
        for (int id : p.players()) {
            if (level.getEntity(id) instanceof ServerPlayer sp) {
                players.add(sp);
            }
        }
        switch (p.action()) {
            case GATHER -> moveUnits(player, npcs, p.pos(), true);
            case TELEPORT -> moveUnits(player, npcs, p.pos(), false);
            case TELEPORT_SELF -> {
                Vec3 old = player.position();
                player.teleportTo(p.pos().x, p.pos().y, p.pos().z);
                pushUndo(player, () -> player.teleportTo(old.x, old.y, old.z));
                done(player, "op.gdynworld.done.teleport_self");
            }
            case COPY -> copy(player, npcs, buildings);
            case PASTE -> paste(player, level, p.pos());
            case UNDO -> {
                Deque<Runnable> stack = UNDO.get(player.getUUID());
                Runnable undo = stack != null ? stack.poll() : null;
                if (undo == null) {
                    FailPayload.toPlayer(player, "op.gdynworld.fail.nothing_to_undo");
                } else {
                    undo.run();
                    done(player, "op.gdynworld.done.undo", stack.size());
                }
            }
            case FACTION -> faction(player, level, npcs, buildings, players, p.arg());
            case SPAWN -> {
                GdynNpc npc = GdynEntities.NPC.get().spawn(level, BlockPos.containing(p.pos()), MobSpawnType.COMMAND);
                if (npc != null) {
                    npc.setOwner(player.getUUID());
                    pushUndo(player, npc::discard);
                    done(player, "op.gdynworld.done.spawn");
                }
            }
            case RULE_SCRIPTS -> com.gaodynasty.gdynworld.internal.script.ScriptNet.openRuleEditor(player);   // 世界（规则）脚本编辑
            case UNIT_SCRIPTS -> {   // 选中的 NPC（优先）、玩家或建筑的脚本挂载编辑
                if (npcs.isEmpty() && !players.isEmpty()) {
                    com.gaodynasty.gdynworld.internal.script.ScriptNet.openPlayerEditor(player, players.get(0));
                } else if (!npcs.isEmpty()) {
                    com.gaodynasty.gdynworld.internal.script.ScriptNet.openEditor(player, npcs.get(0), null);
                } else if (!buildings.isEmpty()) {
                    com.gaodynasty.gdynworld.internal.script.ScriptNet.openEditor(player, null, buildings.get(0));
                } else {
                    FailPayload.toPlayer(player, "op.gdynworld.fail.need_units");
                }
            }
            case HEAL -> {
                if (npcs.isEmpty()) {
                    FailPayload.toPlayer(player, "op.gdynworld.fail.need_units");
                    return;
                }
                // 生命值回满；规则脚本注册、声明了显示的数值列（饱食度、法力……）也回满到显示的上限
                java.util.List<com.gaodynasty.gdynworld.api.script.Column.Floats> bars = new java.util.ArrayList<>();
                for (var c : com.gaodynasty.gdynworld.internal.npc.data.NpcTable.columns()) {
                    if (c instanceof com.gaodynasty.gdynworld.api.script.Column.Floats f && c.spec.display() != null) bars.add(f);
                }
                Map<GdynNpc, float[]> old = new HashMap<>();
                for (GdynNpc npc : npcs) {
                    float[] v = new float[bars.size() + 1];
                    v[0] = npc.getHealth();
                    for (int i = 0; i < bars.size(); i++) {
                        v[i + 1] = bars.get(i).get(npc);
                        bars.get(i).set(npc, bars.get(i).spec.display().max());
                    }
                    old.put(npc, v);
                    npc.setHealth(npc.getMaxHealth());
                }
                pushUndo(player, () -> old.forEach((npc, v) -> {
                    if (npc.isAlive()) {
                        npc.setHealth(v[0]);
                        for (int i = 0; i < bars.size(); i++) bars.get(i).set(npc, v[i + 1]);
                    }
                }));
                done(player, "op.gdynworld.done.heal", npcs.size());
            }
            case INSTANT_BUILD -> instantBuild(player, level, buildings);
            case INSTANT_DEMOLISH -> instantDemolish(player, level, buildings);
            case DELETE -> delete(player, level, npcs, buildings);
            case CLEAR_EMPTY -> clearEmpty(player, level);
            case PAUSE -> {
                boolean now = !com.gaodynasty.gdynworld.internal.npc.NpcClock.paused();
                com.gaodynasty.gdynworld.internal.npc.NpcClock.setPaused(now);
                for (ServerPlayer sp : player.server.getPlayerList().getPlayers()) {
                    sp.displayClientMessage(Component.translatable(now ? "op.gdynworld.done.paused" : "op.gdynworld.done.resumed").withColor(0xFFD60A), true);
                }
            }
            case NPC_LIBRARY -> {}   // 客户端自己开窗口（列表另外要）
            case KILL_NPCS, KILL_ITEMS -> {
                // 渲染范围内（镜头为中心、渲染距离）的 NPC / 掉落物直接移除（不掉东西、不留墓档，压力测试清场用）。不能撤回。
                double r = Math.max(16, Math.min(512, p.arg()));
                net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(p.pos(), p.pos()).inflate(r, level.getHeight(), r);
                Class<? extends Entity> type = p.action() == Action.KILL_NPCS ? GdynNpc.class : net.minecraft.world.entity.item.ItemEntity.class;
                List<? extends Entity> all = level.getEntitiesOfClass(type, box, e -> e.isAlive());
                all.forEach(Entity::discard);
                done(player, p.action() == Action.KILL_NPCS ? "op.gdynworld.done.kill_npcs" : "op.gdynworld.done.kill_items", all.size());
            }
            case CHUNK_SCRIPTS -> com.gaodynasty.gdynworld.internal.script.ScriptNet.openChunkEditor(player,
                    net.minecraft.world.level.ChunkPos.asLong(p.arg(), (int) p.pos().z));
        }
    }

    /** 聚集（排好队形）或传送（保持彼此的相对位置）到这个点。 */
    private static void moveUnits(ServerPlayer player, List<GdynNpc> npcs, Vec3 pos, boolean gather) {
        if (npcs.isEmpty()) {
            FailPayload.toPlayer(player, "op.gdynworld.fail.need_units");
            return;
        }
        Map<GdynNpc, Vec3> old = new LinkedHashMap<>();
        Vec3 center = Vec3.ZERO;
        for (GdynNpc npc : npcs) {
            old.put(npc, npc.position());
            center = center.add(npc.position());
        }
        center = center.scale(1.0 / npcs.size());
        int side = (int) Math.ceil(Math.sqrt(npcs.size()));
        for (int i = 0; i < npcs.size(); i++) {
            GdynNpc npc = npcs.get(i);
            Vec3 to = gather
                    ? pos.add((i % side - (side - 1) / 2.0) * 1.4, 0, (i / side - (side - 1) / 2.0) * 1.4)
                    : new Vec3(pos.x + npc.getX() - center.x, pos.y, pos.z + npc.getZ() - center.z);
            npc.getNavigation().stop();
            npc.teleportTo(to.x, to.y, to.z);
        }
        pushUndo(player, () -> old.forEach((npc, v) -> {
            if (npc.isAlive()) {
                npc.teleportTo(v.x, v.y, v.z);
            }
        }));
        done(player, gather ? "op.gdynworld.done.gather" : "op.gdynworld.done.teleport", npcs.size());
    }

    private static void copy(ServerPlayer player, List<GdynNpc> npcs, List<BuildingInstance> buildings) {
        if (!buildings.isEmpty()) {
            BuildingInstance b = buildings.get(0);
            CLIPBOARD.put(player.getUUID(), new Clipboard(List.of(), List.of(), b.typeId(), b.rotation()));
            done(player, "op.gdynworld.done.copy_building");
            return;
        }
        if (npcs.isEmpty()) {
            FailPayload.toPlayer(player, "op.gdynworld.fail.need_selection");
            return;
        }
        Vec3 center = Vec3.ZERO;
        for (GdynNpc npc : npcs) {
            center = center.add(npc.position());
        }
        center = center.scale(1.0 / npcs.size());
        List<CompoundTag> tags = new ArrayList<>();
        List<Vec3> offsets = new ArrayList<>();
        for (GdynNpc npc : npcs) {
            CompoundTag tag = new CompoundTag();
            npc.saveWithoutId(tag);
            tag.remove("UUID");
            tags.add(tag);
            offsets.add(npc.position().subtract(center));
        }
        CLIPBOARD.put(player.getUUID(), new Clipboard(tags, offsets, null, Rotation.NONE));
        done(player, "op.gdynworld.done.copy_units", npcs.size());
    }

    private static void paste(ServerPlayer player, ServerLevel level, Vec3 pos) {
        Clipboard clip = CLIPBOARD.get(player.getUUID());
        if (clip == null) {
            FailPayload.toPlayer(player, "op.gdynworld.fail.clipboard_empty");
            return;
        }
        if (clip.buildingType() != null) {
            BuildingInstance b = place(player, level, clip.buildingType(), BlockPos.containing(pos), clip.rotation());
            if (b != null) {
                done(player, "op.gdynworld.done.paste_building");
            }
            return;
        }
        List<Entity> spawned = new ArrayList<>();
        for (int i = 0; i < clip.npcs().size(); i++) {
            Vec3 at = pos.add(clip.offsets().get(i).x, 0, clip.offsets().get(i).z);
            CompoundTag rec = clip.npcs().get(i);
            GdynNpc npc = com.gaodynasty.gdynworld.api.script.NpcSpawn.at(level, at)
                    .reason(com.gaodynasty.gdynworld.api.script.SpawnReason.COMMAND).record(rec).fullHealth(false)
                    .yaw(rec.getList("Rotation", 5).getFloat(0)).spawn();
            if (npc != null) {
                spawned.add(npc);
            }
        }
        pushUndo(player, () -> spawned.forEach(Entity::discard));
        done(player, "op.gdynworld.done.paste_units", spawned.size());
    }

    /** 直接把一座建好的建筑放在这里（原来的方块会被替换，撤回时恢复）。 */
    @org.jetbrains.annotations.Nullable
    private static BuildingInstance place(ServerPlayer player, ServerLevel level, ResourceLocation typeId, BlockPos origin, Rotation rotation) {
        BuildingType type = BuildingTypes.get(player.server).get(typeId);
        var template = type != null ? Blueprints.get(level, type.structure()) : null;
        if (template == null) {
            FailPayload.toPlayer(player, "op.gdynworld.fail.no_blueprint");
            return null;
        }
        BoundingBox bounds = Blueprints.bounds(template, origin, rotation);
        for (BuildingInstance other : BuildingManager.get(level).all()) {
            if (other.bounds().intersects(bounds)) {
                FailPayload.toPlayer(player, "message.gdynworld.building_overlap");
                return null;
            }
        }
        BuildingInstance building = new BuildingInstance(UUID.randomUUID(), typeId, origin, rotation, player.getUUID(), bounds, 0.0F);
        BuildingManager.get(level).add(building);
        Map<BlockPos, BlockState> before = setBlocks(level, BuildingPlacement.targets(template, origin, rotation),
                Factions.get(player.server).of(player.getUUID()));
        pushUndo(player, () -> {
            restore(level, before);
            BuildingManager.get(level).remove(building.id());
        });
        return building;
    }

    /** 放下这些方块（可变色的染成阵营色），返回原来的方块（撤回用）。 */
    private static Map<BlockPos, BlockState> setBlocks(ServerLevel level, Map<BlockPos, BlockState> targets, @org.jetbrains.annotations.Nullable DyeColor color) {
        Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        for (var e : targets.entrySet()) {
            if (!level.isLoaded(e.getKey())) {
                continue;
            }
            BlockState now = level.getBlockState(e.getKey());
            if (Dyeables.matches(now, e.getValue())) {
                continue;
            }
            before.put(e.getKey(), now);
            level.setBlock(e.getKey(), Dyeables.recolor(e.getValue(), color), 3);
        }
        return before;
    }

    private static void restore(ServerLevel level, Map<BlockPos, BlockState> before) {
        before.forEach((pos, state) -> {
            if (level.isLoaded(pos)) {
                level.setBlock(pos, state, 3);
            }
        });
    }

    private static void instantBuild(ServerPlayer player, ServerLevel level, List<BuildingInstance> buildings) {
        if (buildings.isEmpty()) {
            FailPayload.toPlayer(player, "op.gdynworld.fail.need_building");
            return;
        }
        Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        Factions factions = Factions.get(player.server);
        for (BuildingInstance b : buildings) {
            BuildingType type = BuildingTypes.get(player.server).get(b.typeId());
            var template = type != null ? Blueprints.get(level, type.structure()) : null;
            if (template != null) {
                before.putAll(setBlocks(level, BuildingPlacement.targets(template, b.origin(), b.rotation()), b.faction(factions)));
            }
        }
        pushUndo(player, () -> restore(level, before));
        done(player, "op.gdynworld.done.instant_build", buildings.size());
    }

    private static void instantDemolish(ServerPlayer player, ServerLevel level, List<BuildingInstance> buildings) {
        if (buildings.isEmpty()) {
            FailPayload.toPlayer(player, "op.gdynworld.fail.need_building");
            return;
        }
        Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        List<BuildingInstance> removed = new ArrayList<>();
        for (BuildingInstance b : buildings) {
            BuildingType type = BuildingTypes.get(player.server).get(b.typeId());
            var template = type != null ? Blueprints.get(level, type.structure()) : null;
            if (template != null) {
                BlueprintCells.placed(BlueprintCells.of(template), b.origin(), b.rotation()).forEach((pos, state) -> {
                    if (level.isLoaded(pos) && Dyeables.matches(level.getBlockState(pos), state)) {
                        before.put(pos, level.getBlockState(pos));
                    }
                });
            }
            BuildingManager.get(level).remove(b.id());
            removed.add(b);
        }
        // 先拆容器以外的（容器里的东西掉出来，原版行为），一次性改成空气。
        before.keySet().forEach(pos -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3));
        pushUndo(player, () -> {
            restore(level, before);
            removed.forEach(b -> BuildingManager.get(level).add(b));
        });
        done(player, "op.gdynworld.done.instant_demolish", buildings.size());
    }

    private static void delete(ServerPlayer player, ServerLevel level, List<GdynNpc> npcs, List<BuildingInstance> buildings) {
        if (npcs.isEmpty() && buildings.isEmpty()) {
            FailPayload.toPlayer(player, "op.gdynworld.fail.need_selection");
            return;
        }
        List<CompoundTag> saved = new ArrayList<>();
        for (GdynNpc npc : npcs) {
            CompoundTag tag = new CompoundTag();
            npc.saveWithoutId(tag);
            saved.add(tag);
            npc.discard();
        }
        List<BuildingInstance> removed = new ArrayList<>();
        for (BuildingInstance b : buildings) {
            BuildingManager.get(level).remove(b.id()); // 只去掉建筑记录，方块留着（和「放弃」一样）
            removed.add(b);
        }
        pushUndo(player, () -> {
            for (CompoundTag tag : saved) {
                GdynNpc npc = GdynEntities.NPC.get().create(level);
                if (npc != null) {
                    npc.load(tag);
                    level.addFreshEntity(npc);
                }
            }
            removed.forEach(b -> BuildingManager.get(level).add(b));
        });
        done(player, "op.gdynworld.done.delete", npcs.size() + buildings.size());
    }

    /** 一键清掉这个维度所有「空建筑」：只放下了、一个方块都还没建（完成度 0），也没人住的。方块本来就没有，只去掉记录。 */
    private static void clearEmpty(ServerPlayer player, ServerLevel level) {
        List<BuildingInstance> empty = new ArrayList<>();
        for (BuildingInstance b : BuildingManager.get(level).all()) {
            if (b.completeness() <= 0.001F && b.residents().isEmpty()) {
                empty.add(b);
            }
        }
        if (empty.isEmpty()) {
            FailPayload.toPlayer(player, "op.gdynworld.fail.no_empty");
            return;
        }
        var sites = com.gaodynasty.gdynworld.internal.npc.task.WorkSites.get(level);
        for (BuildingInstance b : empty) {
            for (var site : new ArrayList<>(sites.all())) {
                if (site instanceof com.gaodynasty.gdynworld.internal.npc.task.BuildOrder o && b.id().equals(o.building())) {
                    sites.cancel(site.id()); // 它的工地也一起撤掉
                }
            }
            BuildingManager.get(level).remove(b.id());
        }
        pushUndo(player, () -> empty.forEach(b -> BuildingManager.get(level).add(b)));
        done(player, "op.gdynworld.done.clear_empty", empty.size());
    }

    private static void faction(ServerPlayer player, ServerLevel level, List<GdynNpc> npcs, List<BuildingInstance> buildings,
                                List<ServerPlayer> players, int colorId) {
        DyeColor color = colorId >= 0 && colorId < 16 ? DyeColor.byId(colorId) : null;
        Factions factions = Factions.get(player.server);
        if (npcs.isEmpty() && buildings.isEmpty() && players.isEmpty()) {
            players = List.of(player); // 什么都没选：改自己的
        }
        List<Runnable> undo = new ArrayList<>();
        for (GdynNpc npc : npcs) {
            boolean oldSet = npc.hasFactionOverride();
            DyeColor old = npc.factionOverrideValue();
            npc.setFactionOverride(true, color);
            undo.add(() -> npc.setFactionOverride(oldSet, old));
        }
        for (BuildingInstance b : buildings) {
            boolean oldSet = b.hasFactionOverride();
            DyeColor old = b.factionOverride();
            b.setFactionOverride(true, color);
            com.gaodynasty.gdynworld.internal.building.BuildingOwnership.recolor(level, b);   // 只换可换色的方块
            undo.add(() -> {
                b.setFactionOverride(oldSet, old);
                com.gaodynasty.gdynworld.internal.building.BuildingOwnership.recolor(level, b);
            });
        }
        for (Player p : players) {
            DyeColor old = factions.of(p.getUUID());
            factions.set(p.getUUID(), color);
            undo.add(() -> factions.set(p.getUUID(), old));
        }
        BuildingManager.get(level).setDirty();
        com.gaodynasty.gdynworld.internal.territory.Territory.invalidateAll();
        com.gaodynasty.gdynworld.internal.building.BuildingSync.sendBuildings(level);
        pushUndo(player, () -> {
            undo.forEach(Runnable::run);
            com.gaodynasty.gdynworld.internal.building.BuildingSync.sendBuildings(level);
        });
        done(player, "op.gdynworld.done.faction", color != null ? Factions.name(color) : Component.translatable("gui.gdynworld.player.no_faction"));
    }
}
