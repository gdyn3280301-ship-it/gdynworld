package com.gaodynasty.gdynworld.internal.economy;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.api.script.Process;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.exec.Groups;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 调度用的共享任务。没有预约：「已经有人在处理多少」就是任务里每个参与者分到的量之和（供给方那边按 plan / unplan 增量记账）。
 * <ul>
 *   <li>{@link Haul}：同一个收货方、同一种资源 = 同一个搬运任务。多派人就是往里加人，每人分一份（从哪拿、拿多少）。</li>
 *   <li>{@link Visit}：同一个供给方、同一种服务 = 同一个上门任务。供给方到场复核（serve），失败的人退出并退避。</li>
 * </ul>
 */
final class Jobs {
    private Jobs() {}

    /** 每个维度：供给方 → 资源 → 已经分出去的量（plan / unplan 增量维护，撮合时不用遍历全部分组）。 */
    private static final Map<ServerLevel, Map<UUID, Map<Res, Long>>> COMMITTED = PerLevel.map();

    private static void account(ServerLevel level, UUID supplier, Res res, long delta) {
        Logistics.bump(level);
        var bySupplier = COMMITTED.computeIfAbsent(level, k -> new HashMap<>());
        var byRes = bySupplier.computeIfAbsent(supplier, k -> new HashMap<>());
        long v = byRes.getOrDefault(res, 0L) + delta;
        if (v <= 0) {
            byRes.remove(res);
            if (byRes.isEmpty()) {
                bySupplier.remove(supplier);
            }
        } else {
            byRes.put(res, v);
        }
    }

    /** 供给方已经分出去多少。 */
    static long committed(ServerLevel level, UUID supplier, Res res) {
        var bySupplier = COMMITTED.get(level);
        var byRes = bySupplier != null ? bySupplier.get(supplier) : null;
        return byRes != null ? byRes.getOrDefault(res, 0L) : 0L;
    }

    /** 一个人分到的一份：从哪个供给方、多少。 */
    record Share(UUID supplier, @Nullable BuildingInstance from, long amount) {}

    abstract static class Planned extends com.gaodynasty.gdynworld.internal.exec.Group {
        final Res res;
        final Map<UUID, Share> shares = new HashMap<>();

        Planned(ServerLevel level, Key key, Res res) {
            super(level, key);
            this.res = res;
        }

        /** 派人之前先记下他分到的那份（加入时用）。供给方已分出去的量同时记账。 */
        void plan(GdynNpc npc, Share share) {
            unplan(npc.getUUID());
            shares.put(npc.getUUID(), share);
            account(level, share.supplier(), res, share.amount());
        }

        /** 撤掉一个人的那份（退出、拿完、派单失败）。 */
        void unplan(UUID npc) {
            Share old = shares.remove(npc);
            if (old != null) {
                account(level, old.supplier(), res, -old.amount());
            }
        }

        /** 这个任务里正在路上 / 分出去的总量。 */
        long inFlight() {
            long n = 0;
            for (Share s : shares.values()) {
                n += s.amount();
            }
            return n;
        }

        @Override
        protected void onLeave(GdynNpc npc) {
            unplan(npc.getUUID());   // 一个人退出只清自己那份
        }

        @Override
        public boolean finished() {
            return false;   // 没人了自然结束
        }
    }

    static final class Haul extends Planned {
        final String demandKey;
        @Nullable
        final UUID to;
        final Item item;

        Haul(ServerLevel level, String demandKey, Res res, Item item, @Nullable UUID to) {
            super(level, new Key("lordera:haul", List.of(demandKey, res)), res);
            this.demandKey = demandKey;
            this.item = item;
            this.to = to;
        }

        @Override
        protected Node member(GdynNpc npc) {
            Share s = shares.get(npc.getUUID());
            return new HaulTask(level, s.from(), item, (int) s.amount(), to, null, null);
        }
    }

    static final class Visit extends Planned {
        final Process.Service service;
        final BuildingInstance at;

        Visit(ServerLevel level, BuildingInstance at, Res res, Process.Service service) {
            super(level, new Key("lordera:visit", List.of(at.id(), res)), res);
            this.at = at;
            this.service = service;
        }

        @Override
        protected Node member(GdynNpc npc) {
            Share s = shares.get(npc.getUUID());
            return new VisitTask(level, at, service, s != null ? s.amount() : 1);
        }
    }

    /** 调度规则：同一个需求的同一种资源只有一个搬运任务（有就复用，没有就新建）。 */
    static Planned haul(Groups tasks, String demandKey, Res res, Item item, @Nullable UUID to) {
        if (tasks.find("lordera:haul", List.of(demandKey, res)) instanceof Planned p) {
            return p;
        }
        return tasks.create(l -> new Haul(l, demandKey, res, item, to));
    }

    /** 调度规则：同一座建筑的同一种服务只有一个上门任务。 */
    static Planned visit(Groups tasks, BuildingInstance at, Res res, Process.Service service) {
        if (tasks.find("lordera:visit", List.of(at.id(), res)) instanceof Planned p) {
            return p;
        }
        return tasks.create(l -> new Visit(l, at, res, service));
    }
}
