package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.NpcData;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.UUID;
import com.gaodynasty.gdynworld.api.script.PerLevel;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@link Update} 的调度：每刻只看挂了带 @Update 脚本的宿主。各自运行的按「所属者的哈希」错开到不同的刻；
 * 分区运行的在同一刻收齐一片的成员，只叫一个负责人。住在建筑里的（数据状态）NPC 在该脚本到点的那一刻扫一遍建筑。
 */
final class UpdateScheduler {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Map<ServerLevel, UpdateWheel> HOSTS = PerLevel.map();
    private static final Map<UUID, Map<String, Resident>> RESIDENT_SCRIPTS = new HashMap<>();
    private static final Map<ServerLevel, Map<String, it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<long[]>>> REGIONS = PerLevel.map();
    private static final long BROKEN = Long.MIN_VALUE;

    // Zero means never called, otherwise tick + 1. Errors belong to one instance and one method.
    static final class State {
        final long[] ticks;
        private Map<UUID, long[]> rows;
        private long pruneAt;
        State(ScriptType type) { ticks = new long[type.updates.size()]; }
        long[] row(UUID id, long now) {
            if (rows == null) rows = new HashMap<>();
            if (now >= pruneAt) {
                pruneAt = now + 6000;
                rows.values().removeIf(times -> {
                    for (long t : times) if (t != 0 && now - t <= 12000) return false;
                    return true;
                });
            }
            return rows.computeIfAbsent(id, k -> new long[ticks.length]);
        }
    }

    private UpdateScheduler() {}

    static void register(ScriptHost host) {
        if (host.updates().length == 0) { unregister(host); return; }
        boolean global = host.owner instanceof net.minecraft.server.MinecraftServer || host.owner instanceof ServerLevel;
        HOSTS.computeIfAbsent(host.level, l -> new UpdateWheel()).register(host, global, global ? 0 : ownerHash(host));
    }

    static void unregister(ScriptHost host) {
        UpdateWheel wheel = HOSTS.get(host.level);
        if (wheel != null) wheel.unregister(host);
    }

    static void clear() {
        HOSTS.clear();
        RESIDENT_SCRIPTS.clear();
        REGIONS.clear();
        spareGroups = null;
    }

    private record Resident(ScriptBase script, State state) {}
    private record Member(ScriptBase script, Object element, Vec3 pos, State state, int index,
                          ScriptHost host, ScriptHost.Attached[] snapshot, ScriptHost.Attached entry) {
        boolean stale() { return host != null && !host.activeUpdate(snapshot, entry); }
    }

    // Owner thread only. Return an empty workspace even when an update fails.
    private static Map<ScriptType.UpdateDef, Map<Long,List<Member>>> spareGroups;

    static void tick(ServerLevel level, List<ScriptType> residentTypes) {
        var grouped = spareGroups;
        spareGroups = null;
        if (grouped == null) grouped = new LinkedHashMap<>();
        try {
            tick(level,residentTypes,grouped);
        } finally {
            grouped.clear();
            spareGroups = grouped;
        }
    }

    private static void tick(ServerLevel level, List<ScriptType> residentTypes,
                             Map<ScriptType.UpdateDef,Map<Long,List<Member>>> grouped) {
        long now = level.getGameTime();
        UpdateWheel wheel = HOSTS.get(level);
        if (wheel != null) wheel.tick(now, task -> {
            ScriptHost host = task.host;
            if (!host.alive) { wheel.unregister(host); return; }
            var a = task.entry;
            var def = task.def;
            if (!host.activeUpdate(task.snapshot, a) || a.state().ticks[task.index] == BROKEN) return;
            if (task.global) {
                global(level, task, now);
                return;
            }
            Vec3 pos = host.owner instanceof net.minecraft.world.entity.LivingEntity living ? living.position()
                    : host.owner instanceof com.gaodynasty.gdynworld.api.script.ChunkArea chunk ? chunk.center()
                    : host.owner instanceof com.gaodynasty.gdynworld.internal.physics.backend.BodyBase body ? body.position()
                    : Vec3.atCenterOf(((BuildingInstance)host.owner).bounds().getCenter());
            if (!dueAt(level, now, def, task.phase, pos)) return;
            Object element = element(host, def);
            if (element == null) return;
            if (task.region) {
                grouped.computeIfAbsent(def, d -> new LinkedHashMap<>())
                        .computeIfAbsent(region(pos, def.annotation().region()), r -> new ArrayList<>())
                        .add(new Member(a.script(), element, pos, a.state(), task.index, host, task.snapshot, a));
            } else run(level, def, a.script(), element, pos, a.state(), task.index, a.state().ticks, task.index);
        });
        if (now % 1200 == 0 && level.dimension() == net.minecraft.world.level.Level.OVERWORLD && !RESIDENT_SCRIPTS.isEmpty()) {
            Set<UUID> alive = new HashSet<>();   // 每分钟清掉已经离屋、死掉的住户的脚本对象（表是全局的：看所有维度的建筑）
            for (ServerLevel l : level.getServer().getAllLevels()) {
                for (BuildingInstance b : BuildingManager.get(l).all()) {
                    for (CompoundTag resident : b.residents()) {
                        if (resident.hasUUID("UUID")) {
                            alive.add(resident.getUUID("UUID"));
                        }
                    }
                }
            }
            RESIDENT_SCRIPTS.keySet().removeIf(k -> !alive.contains(k));
        }
        // 住在建筑里的（数据状态）：只在这个脚本到点的那一刻扫一遍。
        for (ScriptType type : residentTypes) {
            for (int index = 0; index < type.updates.size(); index++) {
                ScriptType.UpdateDef def = type.updates.get(index);
                if (def.elem() != ScriptType.UpdateDef.Elem.DATA_ONLY && def.elem() != ScriptType.UpdateDef.Elem.DATA_OR_ENTITY) {
                    continue;
                }
                if (!due(now, def, def.id().hashCode() + 7)) {
                    continue;
                }
                for (BuildingInstance b : BuildingManager.get(level).all()) {
                    Vec3 pos = Vec3.atCenterOf(b.bounds().getCenter());
                    if (!dueAt(level, now, def, def.id().hashCode() + 7, pos)) {
                        continue;   // 逻辑 LOD：这座建筑这一刻降频 / 暂停
                    }
                    for (CompoundTag resident : b.residents()) {
                        if (!hasScript(resident, type) || !resident.hasUUID("UUID")) {
                            continue;
                        }
                        UUID id = resident.getUUID("UUID");
                        Resident instance = residentScript(id, type);
                        if (instance == null || instance.state.ticks[index] == BROKEN) continue;
                        NpcData data = NpcData.of(id);
                        if (data == null) continue;
                        if (def.annotation().region() > 0) {
                            grouped.computeIfAbsent(def, d -> new LinkedHashMap<>())
                                    .computeIfAbsent(region(pos, def.annotation().region()), r -> new ArrayList<>()).add(
                                    new Member(instance.script, data, pos, instance.state, index, null, null, null));
                        } else {
                            run(level, def, instance.script, data, pos, instance.state, index, instance.state.ticks, index);
                        }
                    }
                }
            }
        }
        if (now % 6000 == 0) {
            var clocks = REGIONS.get(level);
            if (clocks != null) clocks.values().removeIf(table -> {
                table.values().removeIf(t -> now - t[0] > 12000);
                return table.isEmpty();
            });   // 很久没跑的（卸载了的）清掉
        }
        if (grouped.isEmpty()) return;
        grouped.forEach((def, regions) -> regions.forEach((regionKey, members) -> {
            members.removeIf(Member::stale);
            List<Object> elements = new ArrayList<>();
            for (Member m : members) {
                elements.add(m.element());
            }
            if (!elements.isEmpty()) {
                Member lead = members.get(0);   // 第一个就是这一片的负责人；deltaTime 按维度 + 区域 + 回调记，换负责人也接着算
                long[] clock = def.invoker().arity != 2 ? null
                        : REGIONS.computeIfAbsent(level, l -> new HashMap<>())
                                .computeIfAbsent(def.id(), k -> new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>())
                                .computeIfAbsent(regionKey.longValue(), k -> new long[1]);
                run(level, def, lead.script, elements, lead.pos, lead.state, lead.index, clock, 0);
            }
        }));
    }

    /**
     * 规则 / 维度脚本的 @Update：参数是服务器 / 维度的，到点跑一次；参数是 NPC（GdynNpc / NpcData）的，到点对所有 NPC
     * （维度脚本：这个维度的）跑一遍——按数据表的行走，在场的、住在建筑里的都算（看 state）。
     */
    private static void global(ServerLevel level, UpdateWheel.Task task, long now) {
        var host = task.host;
        var a = task.entry;
        var def = task.def;
        State state = a.state();
        int index = task.index;
        if (def.elem() == ScriptType.UpdateDef.Elem.GLOBAL) {
            run(level, def, a.script(), host.owner, Vec3.ZERO, state, index, state.ticks, index);
            return;
        }
        var dim = host.owner instanceof ServerLevel l ? l.dimension() : null;
        var snapshot = host.updates();
        com.gaodynasty.gdynworld.internal.npc.data.NpcTable.forEachRow(r -> {
            if (!host.activeUpdate(snapshot, a)) return;
            if (dim != null && dim != com.gaodynasty.gdynworld.internal.npc.data.NpcTable.dimension(r)) {
                return;
            }
            GdynNpc e = com.gaodynasty.gdynworld.internal.npc.data.NpcTable.entity(r);
            Object element = switch (def.elem()) {
                case ENTITY -> e;
                case DATA_ONLY -> e == null ? NpcData.of(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.uuid(r)) : null;
                default -> NpcData.of(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.uuid(r));
            };
            if (element != null && state.ticks[index] != BROKEN) {
                long[] clock = def.invoker().arity == 2
                        ? state.row(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.uuid(r), now) : null;
                double near = def.annotation().nearPlayers();
                if (near > 0 && !level.hasNearbyAlivePlayer(
                        com.gaodynasty.gdynworld.internal.npc.data.NpcTable.x(r),
                        com.gaodynasty.gdynworld.internal.npc.data.NpcTable.y(r),
                        com.gaodynasty.gdynworld.internal.npc.data.NpcTable.z(r),near)) return;
                invoke(level,def,a.script(),element,state,index,clock,index);
            }
        });
    }

    /**
     * 到点了没有，算上逻辑 LOD：声明了 {@code lod} 的，离玩家远就把间隔乘上倍率（降频），允许暂停的在最远一档直接不跑。
     * 倍率后的间隔是原间隔的整数倍，所以「原间隔到点」是必要条件，外层可以先用它粗筛。
     */
    private static boolean dueAt(ServerLevel level, long now, ScriptType.UpdateDef def, int phase, Vec3 pos) {
        var allowed = def.annotation().lod();
        if (allowed == com.gaodynasty.gdynworld.api.script.Lod.OFF) {
            return true;
        }
        var lod = com.gaodynasty.gdynworld.api.script.Lod.at(level, pos);
        if (lod == com.gaodynasty.gdynworld.api.script.Lod.OFF) {
            return true;
        }
        if (lod == com.gaodynasty.gdynworld.api.script.Lod.HIGH && allowed == com.gaodynasty.gdynworld.api.script.Lod.HIGH) {
            return false;   // 暂停
        }
        int mult = lod == com.gaodynasty.gdynworld.api.script.Lod.MEDIUM ? com.gaodynasty.gdynworld.internal.config.GdynServerConfig.lodMediumMultiplier()
                : com.gaodynasty.gdynworld.internal.config.GdynServerConfig.lodHighMultiplier();
        long interval = (long) Math.max(1, def.interval()) * com.gaodynasty.gdynworld.api.script.ServerLoad.stretch(Math.max(1, mult));   // 服务器超载时远处的再让一让
        return Math.floorMod(now + phase, interval) == 0;
    }

    private static boolean due(long now, ScriptType.UpdateDef def, int phase) {
        int interval = Math.max(1, def.interval());
        return Math.floorMod(now + phase, interval) == 0;
    }

    private static int ownerHash(ScriptHost host) {
        return host.owner instanceof GdynNpc npc ? npc.getUUID().hashCode()
                : host.owner instanceof com.gaodynasty.gdynworld.api.script.ChunkArea chunk ? Long.hashCode(chunk.chunk())
                : host.owner instanceof net.minecraft.world.entity.LivingEntity living ? living.getUUID().hashCode()
                : host.owner instanceof com.gaodynasty.gdynworld.internal.physics.backend.BodyBase body ? body.id().hashCode()
                : ((BuildingInstance) host.owner).id().hashCode();
    }

    private static long region(Vec3 pos, int size) {
        int cx = Math.floorDiv(net.minecraft.util.Mth.floor(pos.x) >> 4, size);
        int cz = Math.floorDiv(net.minecraft.util.Mth.floor(pos.z) >> 4, size);
        return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
    }

    /** 传给方法的东西：实体、包成 NpcData 的实体、或建筑。不该跑的返回 null。 */
    @org.jetbrains.annotations.Nullable
    private static Object element(ScriptHost host, ScriptType.UpdateDef def) {
        if (host.owner instanceof GdynNpc npc) {
            return def.elem() == ScriptType.UpdateDef.Elem.DATA_OR_ENTITY ? NpcData.of(npc) : npc;
        }
        if (host.owner instanceof com.gaodynasty.gdynworld.api.script.ChunkArea chunk) {
            return chunk;
        }
        if (host.owner instanceof net.minecraft.world.entity.LivingEntity living) {
            return living;   // 玩家、原版和模组生物
        }
        if (host.owner instanceof com.gaodynasty.gdynworld.internal.physics.backend.BodyBase body) {
            return body.active() && body.simulated() ? body : null;   // 区块没加载的不跑
        }
        BuildingInstance b = (BuildingInstance) host.owner;
        if (def.annotation().whileWorking() && (!b.functional() || b.demolishing())) {
            return null;
        }
        return b;
    }

    private static void run(ServerLevel level, ScriptType.UpdateDef def, ScriptBase script, Object arg, Vec3 pos,
                            State state, int index, long[] clock, int clockIndex) {
        double near = def.annotation().nearPlayers();
        if (near > 0 && !level.hasNearbyAlivePlayer(pos.x, pos.y, pos.z, near)) {
            return;
        }
        invoke(level,def,script,arg,state,index,clock,clockIndex);
    }

    private static void invoke(ServerLevel level, ScriptType.UpdateDef def, ScriptBase script, Object arg,
                               State state, int index, long[] clock, int clockIndex) {
        try (var span = CallbackProfiler.enter(script.getClass(), "update", def.id())) {
            if (def.invoker().arity == 2) {
                // deltaTime 按对象或区域记录，两次执行之间的游戏刻。
                long now = level.getGameTime();
                long last = clock[clockIndex];
                clock[clockIndex] = now + 1;
                int delta = last != 0 ? (int)Math.min(Integer.MAX_VALUE, now + 1 - last) : Math.max(1, def.interval());
                def.invoker().update(ScriptInherit.target(script, def.path()), arg, delta);
            } else {
                def.invoker().update(ScriptInherit.target(script, def.path()), arg);
            }
        } catch (Throwable t) {
            if (com.gaodynasty.gdynworld.api.script.ScriptFaults.record(script.getClass(),def.id(),arg,t)) LOGGER.error("@Update {} failed; it is now off for this attachment", def.id(),
                    t);
            state.ticks[index] = BROKEN;
        }
    }

    /** 住户（存档数据）挂没挂这个脚本：看它存的挂载列表。默认启用的 NPC 脚本也算。 */
    private static boolean hasScript(CompoundTag resident, ScriptType type) {
        if (type.defaultOn) {
            return true;
        }
        if (!resident.contains("Scripts", Tag.TAG_COMPOUND)) return false;
        for (Tag t : resident.getCompound("Scripts").getList("List", Tag.TAG_COMPOUND)) {
            CompoundTag rec = (CompoundTag) t;
            if (rec.getString("Script").equals(type.id) && (!rec.contains("On") || rec.getBoolean("On"))) {
                return true;
            }
        }
        return false;
    }

    @org.jetbrains.annotations.Nullable
    private static Resident residentScript(UUID id, ScriptType type) {
        var scripts = RESIDENT_SCRIPTS.computeIfAbsent(id, k -> new HashMap<>());
        Resident resident = scripts.get(type.id);
        if (resident == null || resident.script.getClass() != type.type) {
            try {
                resident = new Resident(type.type.getDeclaredConstructor().newInstance(), new State(type));
            } catch (ReflectiveOperationException e) {
                return null;
            }
            scripts.put(type.id, resident);
        }
        return resident;
    }
}
