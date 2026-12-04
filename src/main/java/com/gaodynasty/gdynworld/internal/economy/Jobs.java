package com.gaodynasty.gdynworld.internal.economy;

import com.gaodynasty.gdynworld.api.script.Offers;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import com.gaodynasty.gdynworld.internal.npc.task.Task;
import com.gaodynasty.gdynworld.internal.npc.task.TaskManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 调度用的共享任务。没有预约：「已经有人在处理多少」就是任务里每个参与者分到的量之和。
 * <ul>
 *   <li>{@link Haul}：同一个收货方、同一种资源 = 同一个搬运任务。多派人就是往里加人，每人分一份（从哪拿、拿多少）。</li>
 *   <li>{@link Visit}：同一个供给方、同一种服务 = 同一个上门任务。供给方到场复核（serve），失败的人退出并退避。</li>
 * </ul>
 */
final class Jobs {
    private Jobs() {}

    /** 一个人分到的一份：从哪个供给方、多少。 */
    record Share(UUID supplier, @Nullable BuildingInstance from, long amount) {}

    abstract static class Planned extends Task {
        final Res res;
        final Map<UUID, Share> shares = new HashMap<>();

        Planned(ServerLevel level, Key key, Res res) {
            super(level, key);
            this.res = res;
        }

        /** 派人之前先记下他分到的那份（加入时用）。 */
        void plan(GdynNpc npc, Share share) {
            shares.put(npc.getUUID(), share);
        }

        /** 这个任务里正在路上 / 分出去的总量。 */
        long inFlight() {
            long n = 0;
            for (Share s : shares.values()) {
                n += s.amount();
            }
            return n;
        }

        long from(UUID supplier) {
            long n = 0;
            for (Share s : shares.values()) {
                if (s.supplier().equals(supplier)) {
                    n += s.amount();
                }
            }
            return n;
        }

        @Override
        protected void onLeave(GdynNpc npc) {
            shares.remove(npc.getUUID());   // 一个人退出只清自己那份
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
        protected NpcTask behaviour(GdynNpc npc) {
            Share s = shares.get(npc.getUUID());
            return new HaulTask(level, s.from(), item, (int) s.amount(), to, null, null);
        }
    }

    static final class Visit extends Planned {
        final Offers.Service service;
        final BuildingInstance at;

        Visit(ServerLevel level, BuildingInstance at, Res res, Offers.Service service) {
            super(level, new Key("lordera:visit", List.of(at.id(), res)), res);
            this.at = at;
            this.service = service;
        }

        @Override
        protected NpcTask behaviour(GdynNpc npc) {
            Share s = shares.get(npc.getUUID());
            return new VisitTask(level, at, service, s != null ? s.amount() : 1);
        }
    }

    /** 调度规则：同一个需求的同一种资源只有一个搬运任务（有就复用，没有就新建）。 */
    static Planned haul(TaskManager tasks, String demandKey, Res res, Item item, @Nullable UUID to) {
        if (tasks.find("lordera:haul", List.of(demandKey, res)) instanceof Planned p) {
            return p;
        }
        return tasks.create(l -> new Haul(l, demandKey, res, item, to));
    }

    /** 调度规则：同一座建筑的同一种服务只有一个上门任务。 */
    static Planned visit(TaskManager tasks, BuildingInstance at, Res res, Offers.Service service) {
        if (tasks.find("lordera:visit", List.of(at.id(), res)) instanceof Planned p) {
            return p;
        }
        return tasks.create(l -> new Visit(l, at, res, service));
    }
}
