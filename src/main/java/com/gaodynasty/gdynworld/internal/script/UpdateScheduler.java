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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@link Update} 的调度：每刻只看挂了带 @Update 脚本的宿主。各自运行的按「所属者的哈希」错开到不同的刻；
 * 分区运行的在同一刻收齐一片的成员，只叫一个负责人。住在建筑里的（数据状态）NPC 在该脚本到点的那一刻扫一遍建筑。
 */
final class UpdateScheduler {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Map<ServerLevel, Set<ScriptHost>> HOSTS = com.gaodynasty.gdynworld.api.script.PerLevel.map();
    /** 住户用的脚本对象：住户 UUID / 脚本名 → 对象（字段在住户住着期间保留）。 */
    private static final Map<String, ScriptBase> RESIDENT_SCRIPTS = new HashMap<>();
    /** 出过错的（挂载 + 方法），不再调用。 */
    private static final Set<String> BROKEN = new HashSet<>();
    /** 每个回调（按对象 / 挂载实例）上次实际执行的游戏刻，算 deltaTime。 */
    private static final Map<String, Long> LAST_RUN = new HashMap<>();

    private UpdateScheduler() {}

    static void register(ScriptHost host) {
        if (host.updates().length == 0) unregister(host);
        else HOSTS.computeIfAbsent(host.level, l -> new LinkedHashSet<>()).add(host);
    }

    static void unregister(ScriptHost host) {
        Set<ScriptHost> set = HOSTS.get(host.level);
        if (set != null) {
            set.remove(host);
        }
    }

    static void clear() {
        HOSTS.clear();
        RESIDENT_SCRIPTS.clear();
        BROKEN.clear();
        LAST_RUN.clear();
    }

    /** 一个成员：哪个脚本对象、传给方法的东西、它在哪（分区和附近有没有人用）。 */
    private record Member(ScriptBase script, Object element, Vec3 pos, String brokenKey, String clockKey,
                          ScriptHost host, ScriptHost.Attached[] snapshot, ScriptHost.Attached entry) {
        private Member(ScriptBase script, Object element, Vec3 pos, String broken, String clock) {
            this(script, element, pos, broken, clock, null, null, null);
        }
        boolean stale() { return host != null && !host.activeUpdate(snapshot, entry); }

        private Member(ScriptBase script, Object element, Vec3 pos, String key) {
            this(script, element, pos, key, key, null, null, null);
        }
    }

    static void tick(ServerLevel level, Map<String, ScriptType> types) {
        long now = level.getGameTime();
        // 分区的：按（脚本.方法）→（区域）收集，这一刻到点的才收。
        Map<ScriptType.UpdateDef, Map<Long, List<Member>>> grouped = new LinkedHashMap<>();
        Set<ScriptHost> hosts = HOSTS.get(level);
        if (hosts != null) {
            for (ScriptHost host : hosts.toArray(new ScriptHost[0])) {
                if (!host.alive) {
                    hosts.remove(host);
                    continue;
                }
                var snapshot = host.updates();
                for (ScriptHost.Attached a : snapshot) {
                    for (ScriptType.UpdateDef def : a.type().updates) {
                        if (!host.activeUpdate(snapshot, a)) break;
                        if (host.owner instanceof net.minecraft.server.MinecraftServer || host.owner instanceof ServerLevel) {
                            global(level, host, a, def, now);   // 规则 / 维度脚本
                            continue;
                        }
                        if (def.elem() == ScriptType.UpdateDef.Elem.DATA_ONLY) {
                            continue; // 只对住户的，实体不跑
                        }
                        Vec3 pos = host.owner instanceof GdynNpc npc ? npc.position()
                                : host.owner instanceof com.gaodynasty.gdynworld.api.script.ChunkArea chunk ? chunk.center()
                                : host.owner instanceof net.minecraft.world.entity.LivingEntity living ? living.position()
                                : host.owner instanceof com.gaodynasty.gdynworld.internal.physics.backend.BodyBase body ? body.position()
                                : Vec3.atCenterOf(((BuildingInstance) host.owner).bounds().getCenter());
                        boolean region = def.annotation().region() > 0;
                        if (!dueAt(level, now, def, region ? def.id().hashCode() : ownerHash(host), pos)) {
                            continue;   // 没到点：什么都不建（大军团每刻大多数在这里就走了）
                        }
                        Object element = element(host, def);
                        if (element == null) {
                            continue;
                        }
                        String broken = System.identityHashCode(a) + "/" + def.id();
                        if (BROKEN.contains(broken)) {
                            continue;
                        }
                        if (region) {
                            grouped.computeIfAbsent(def, d -> new LinkedHashMap<>())
                                    .computeIfAbsent(region(pos, def.annotation().region()), r -> new ArrayList<>())
                                    .add(new Member(a.script(), element, pos, broken, broken, host, snapshot, a));
                        } else {
                            run(level, def, new Member(a.script(), element, pos, broken), null);
                        }
                    }
                }
            }
        }
        if (now % 1200 == 0 && level.dimension() == net.minecraft.world.level.Level.OVERWORLD && !RESIDENT_SCRIPTS.isEmpty()) {
            Set<String> alive = new HashSet<>();   // 每分钟清掉已经离屋、死掉的住户的脚本对象（表是全局的：看所有维度的建筑）
            for (ServerLevel l : level.getServer().getAllLevels()) {
                for (BuildingInstance b : BuildingManager.get(l).all()) {
                    for (CompoundTag resident : b.residents()) {
                        if (resident.hasUUID("UUID")) {
                            alive.add(resident.getUUID("UUID").toString());
                        }
                    }
                }
            }
            RESIDENT_SCRIPTS.keySet().removeIf(k -> !alive.contains(k.substring(0, k.indexOf('/'))));
        }
        // 住在建筑里的（数据状态）：只在这个脚本到点的那一刻扫一遍。
        for (ScriptType type : types.values()) {
            for (ScriptType.UpdateDef def : type.updates) {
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
                        ScriptBase script = residentScript(resident, type);
                        if (script == null) {
                            continue;
                        }
                        String broken = resident.getUUID("UUID") + "/" + def.id();
                        if (BROKEN.contains(broken)) {
                            continue;
                        }
                        NpcData data = NpcData.of(resident.getUUID("UUID"));
                        if (data == null) {
                            continue;
                        }
                        Member m = new Member(script, data, pos, broken);
                        if (def.annotation().region() > 0) {
                            grouped.computeIfAbsent(def, d -> new LinkedHashMap<>())
                                    .computeIfAbsent(region(pos, def.annotation().region()), r -> new ArrayList<>()).add(m);
                        } else {
                            run(level, def, m, null);
                        }
                    }
                }
            }
        }
        if (now % 6000 == 0) {
            LAST_RUN.values().removeIf(t -> now - t > 12000);   // 很久没跑的（卸载了的）清掉
        }
        grouped.forEach((def, regions) -> regions.forEach((regionKey, members) -> {
            members.removeIf(Member::stale);
            List<Object> elements = new ArrayList<>();
            for (Member m : members) {
                elements.add(m.element());
            }
            if (!elements.isEmpty()) {
                Member lead = members.get(0);   // 第一个就是这一片的负责人；deltaTime 按维度 + 区域 + 回调记，换负责人也接着算
                run(level, def, new Member(lead.script(), lead.element(), lead.pos(),
                        level.dimension().location() + "/" + regionKey + "/" + def.id()), elements);
            }
        }));
    }

    /**
     * 规则 / 维度脚本的 @Update：参数是服务器 / 维度的，到点跑一次；参数是 NPC（GdynNpc / NpcData）的，到点对所有 NPC
     * （维度脚本：这个维度的）跑一遍——按数据表的行走，在场的、住在建筑里的都算（看 state）。
     */
    private static void global(ServerLevel level, ScriptHost host, ScriptHost.Attached a, ScriptType.UpdateDef def, long now) {
        if (!due(now, def, def.id().hashCode())) {
            return;
        }
        String broken = System.identityHashCode(a) + "/" + def.id();
        if (BROKEN.contains(broken)) {
            return;
        }
        if (def.elem() == ScriptType.UpdateDef.Elem.GLOBAL) {
            run(level, def, new Member(a.script(), host.owner, Vec3.ZERO, broken), null);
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
            if (element != null && !BROKEN.contains(broken)) {
                String clockKey = def.method().getParameterCount() == 2
                        ? broken + "/" + com.gaodynasty.gdynworld.internal.npc.data.NpcTable.uuid(r) : broken;
                run(level, def, new Member(a.script(), element, new Vec3(com.gaodynasty.gdynworld.internal.npc.data.NpcTable.x(r),
                        com.gaodynasty.gdynworld.internal.npc.data.NpcTable.y(r), com.gaodynasty.gdynworld.internal.npc.data.NpcTable.z(r)), broken, clockKey), null);
            }
        });
    }

    /**
     * 到点了没有，算上逻辑 LOD：声明了 {@code lod} 的，离玩家远就把间隔乘上倍率（降频），允许暂停的在最远一档直接不跑。
     * 倍率后的间隔是原间隔的整数倍，所以「原间隔到点」是必要条件，外层可以先用它粗筛。
     */
    private static boolean dueAt(ServerLevel level, long now, ScriptType.UpdateDef def, int phase, Vec3 pos) {
        if (!due(now, def, phase)) {
            return false;
        }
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

    private static void run(ServerLevel level, ScriptType.UpdateDef def, Member m, @org.jetbrains.annotations.Nullable List<Object> group) {
        double near = def.annotation().nearPlayers();
        if (near > 0 && !level.hasNearbyAlivePlayer(m.pos().x, m.pos().y, m.pos().z, near)) {
            return;
        }
        try (var span = CallbackProfiler.enter(m.script().getClass(), "update", def.id())) {
            Object arg = group != null ? group : m.element();
            if (def.method().getParameterCount() == 2) {
                // deltaTime 按对象或区域记录，两次执行之间的游戏刻。
                long now = level.getGameTime();
                Long last = LAST_RUN.put(m.clockKey(), now);
                int delta = last != null ? (int) Math.min(Integer.MAX_VALUE, now - last) : Math.max(1, def.interval());
                def.method().invoke(ScriptInherit.target(m.script(), def.path()), arg, delta);
            } else {
                def.method().invoke(ScriptInherit.target(m.script(), def.path()), arg);
            }
        } catch (Throwable t) {
            LOGGER.error("@Update {} failed; it is now off for this attachment", def.id(),
                    t instanceof java.lang.reflect.InvocationTargetException ite ? ite.getCause() : t);
            BROKEN.add(m.brokenKey());
        }
    }

    /** 住户（存档数据）挂没挂这个脚本：看它存的挂载列表。默认启用的 NPC 脚本也算。 */
    private static boolean hasScript(CompoundTag resident, ScriptType type) {
        if (type.defaultOn) {
            return true;
        }
        for (Tag t : resident.getCompound("Scripts").getList("List", Tag.TAG_COMPOUND)) {
            CompoundTag rec = (CompoundTag) t;
            if (rec.getString("Script").equals(type.id) && (!rec.contains("On") || rec.getBoolean("On"))) {
                return true;
            }
        }
        return false;
    }

    @org.jetbrains.annotations.Nullable
    private static ScriptBase residentScript(CompoundTag resident, ScriptType type) {
        String key = resident.getUUID("UUID") + "/" + type.name;
        ScriptBase script = RESIDENT_SCRIPTS.get(key);
        if (script == null || script.getClass() != type.type) {
            try {
                script = type.type.getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException e) {
                return null;
            }
            RESIDENT_SCRIPTS.put(key, script);
        }
        return script;
    }
}
