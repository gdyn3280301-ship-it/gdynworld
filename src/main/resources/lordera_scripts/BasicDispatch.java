package core;

import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Consider;
import com.gaodynasty.gdynworld.api.script.Coordinator;
import com.gaodynasty.gdynworld.api.script.Properties;
import com.gaodynasty.gdynworld.api.script.DispatchPolicy;
import com.gaodynasty.gdynworld.api.script.HookPoints;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.SupplyDemand;
import com.gaodynasty.gdynworld.api.script.SupplyDemand.Demand;
import com.gaodynasty.gdynworld.api.script.SupplyDemand.Snapshot;
import com.gaodynasty.gdynworld.api.script.SupplyDemand.Supply;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.Work;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.gaodynasty.gdynworld.api.script.PerLevel;

/**
 * 核心内置规则脚本 core:BasicDispatch：默认的自动调度器。每个维度开一个主调度器（{@link Coordinator}，{@code main() = true}：
 * 不申请授权、避开授权给别的上层的 NPC）。<b>通知式</b>：每 {@code interval} 刻只比一下 {@link SupplyDemand#version}，
 * 没变化就什么都不做；有变化（或者到了保底心跳 {@code heartbeat}）才撮合一轮：
 * <ol>
 *   <li>收集（{@link SupplyDemand#collect}，核心只重算标脏的来源）；</li>
 *   <li>建这一轮的策略（{@link DispatchPolicy}，默认值来自本脚本的参数），交给修改点 {@code tree:lordera:dispatch/policy} 让别的脚本改；</li>
 *   <li>需求按策略排序、过滤、先问 {@code withOverride}；剩下的找分数最高的供给，按渠道顺序取第一个两边都接受的；</li>
 *   <li>执行：远程当场转、上工派人修、上门让要服务的人自己去、搬运挑一个人（帮手优先，再按分数挑附近的人）。
 *       派给某个 NPC 之前都先问愿不愿意（{@link Consider}，修改点 {@code lordera:decide/score}）：否决的跳过，分数高的优先。</li>
 * </ol>
 * 关掉这个脚本自动调度就停了（已经派出去的单子照常做完）。要换一套写法，关掉它、写自己的调度器脚本。
 */
@Script(defaultOn = true)
public class BasicDispatch extends RuleScript {
    public static final String KIND = "lordera:main";
    static final Param.Int INTERVAL = Param.integer("interval", 20).range(5, 200).step(5);
    static final Param.Int HEARTBEAT = Param.integer("heartbeat", 400).range(100, 2400).step(100);
    static final Param.Int REPAIR_CREW = Param.integer("repair_crew", 2).range(0, 8);
    static final Param.Dbl RANGE = Param.decimal("range", 128).range(16, 256).step(16);

    private final Map<ServerLevel, Main> mains = PerLevel.map();

    /** 每个维度保证有一个主调度器（第一次、或者被结束了的时候开）。 */
    @Update(interval = 40)
    public void ensure(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            Main m = mains.get(level);
            if (m == null || m.ended()) {
                mains.put(level, Coordinator.start(level, new Main(level)));
            }
        }
    }

    @Override
    public void onDetach(MinecraftServer server) {
        mains.values().forEach(Coordinator::end);
        mains.clear();
    }

    /** 这一轮的策略：默认值 + 参数，再交给修改点。 */
    public DispatchPolicy policy(ServerLevel level) {
        DispatchPolicy p = DispatchPolicy.defaults()
                .interval(INTERVAL.getInt(this))
                .heartbeat(HEARTBEAT.getInt(this))
                .repairCrew(REPAIR_CREW.getInt(this))
                .range(RANGE.getDouble(this));
        return HookPoints.wrap(level, "lordera:dispatch/policy", p);
    }

    /** 一个维度的主调度器。 */
    public class Main extends Coordinator {
        private int interval = INTERVAL.getInt(BasicDispatch.this);
        private long seen = -1, nextHeartbeat;

        Main(ServerLevel level) {
            super(level, KIND);
        }

        @Override
        protected boolean main() {
            return true;
        }

        @Override
        protected int interval() {
            return interval;
        }

        @Override
        protected void decide() {
            long now = level.getGameTime();
            boolean beat = now >= nextHeartbeat;
            if (!beat && SupplyDemand.version(level) == seen) {
                return;   // 什么都没变
            }
            DispatchPolicy p = policy(level);
            interval = p.interval();
            if (beat) {
                nextHeartbeat = now + p.heartbeat();
                SupplyDemand.refreshAll(level);
            }
            Snapshot snap = SupplyDemand.collect(level, p.repairCrew());
            seen = SupplyDemand.version(level);   // 这一轮自己派单造成的变化下一轮再看
            if (snap.demands().isEmpty()) {
                return;
            }
            List<Demand> demands = new ArrayList<>(snap.demands());
            demands.sort(p.order());
            for (Demand d : demands) {
                if (p.wants(snap, d) && !p.overridden(snap, d)) {
                    match(p, snap, d);
                }
            }
        }

        private void match(DispatchPolicy p, Snapshot snap, Demand d) {
            long want = SupplyDemand.wanted(level, d);
            if (want <= 0) {
                return;
            }
            if (d.res().isStaff()) {   // 生产建筑缺人：不找供给，直接挑附近闲着、愿意的人去入职
                staff(p, snap, d, want);
                return;
            }
            double r2 = p.range() * p.range();
            Supply best = null;
            Channel bestCh = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (Supply s : snap.supplies(d.res())) {
                if (s.pos().distanceToSqr(d.pos()) > r2) {
                    continue;
                }
                Channel ch = channel(p, d, s);
                if (ch == null || SupplyDemand.remaining(level, s) <= 0 || !p.allows(snap, d, s)) {
                    continue;
                }
                if (s.npc() != null && !SupplyDemand.available(s.npc(), d.priority(), d.res(), ch)) {
                    continue;   // 这个人在做更急的
                }
                double score = p.score(snap, d, s);
                if (s.npc() != null) {   // 派这个人去干活：先问愿不愿意
                    Consider c = consider(s.npc(), d, s, ch, Consider.Source.FACTION, s.pos().distanceTo(d.pos()));
                    if (!c.accepted()) {
                        continue;
                    }
                    score += c.rankBonus();
                }
                if (score > bestScore) {
                    best = s;
                    bestCh = ch;
                    bestScore = score;
                }
            }
            if (best == null) {
                return;
            }
            long amount = Math.min(want, SupplyDemand.remaining(level, best));
            switch (bestCh) {
                case WORK -> SupplyDemand.repair(this, best.npc(), d);
                case REMOTE -> SupplyDemand.transfer(d, best, amount);
                case VISIT -> {
                    if (SupplyDemand.available(d.npc(), d.priority(), d.res(), Channel.VISIT)
                            && consider(d.npc(), d, best, Channel.VISIT, Consider.Source.SELF, best.pos().distanceTo(d.pos())).accepted()) {
                        SupplyDemand.visit(this, d, best, amount);
                    }
                }
                case HAUL -> {
                    GdynNpc hauler = hauler(p, snap, d, best);
                    if (hauler != null) {
                        SupplyDemand.haul(this, d, best, hauler, amount);
                    }
                }
            }
        }

        /** 缺人：一轮最多补 {@code want} 个，按策略分数加愿不愿意（职业偏好也在里面）挑。 */
        private void staff(DispatchPolicy p, Snapshot snap, Demand d, long want) {
            String work = d.process() != null && d.process().work() != null ? d.process().work() : Work.PRODUCE;
            List<GdynNpc> picked = new ArrayList<>();
            for (long i = 0; i < want; i++) {
                GdynNpc best = null;
                double bestScore = Double.NEGATIVE_INFINITY;
                for (GdynNpc n : SupplyDemand.nearby(level, d.pos(), p.range(), d.side())) {
                    if (picked.contains(n) || !SupplyDemand.available(n, d.priority(), d.res(), Channel.WORK) || !SupplyDemand.canStaff(n, d)) {
                        continue;
                    }
                    Consider c = Consider.of(n, work, Consider.Source.FACTION, d.process(), d.res(), d.priority(), n.position().distanceTo(d.pos()));
                    if (!c.accepted()) {
                        continue;
                    }
                    double score = p.score(snap, d, n) + c.rankBonus();
                    if (score > bestScore) {
                        best = n;
                        bestScore = score;
                    }
                }
                if (best == null || !SupplyDemand.staff(this, best, d, work)) {
                    return;
                }
                picked.add(best);
            }
        }

        /** 策略的渠道顺序里第一个两边都接受的。 */
        private Channel channel(DispatchPolicy p, Demand d, Supply s) {
            for (Channel ch : p.channels()) {
                if (SupplyDemand.accepts(d, s, ch) && privateOk(d, s, ch)) {
                    return ch;
                }
            }
            return null;
        }

        /** 私宅（建筑归某个 NPC）：默认只给房主自己用，阵营调度不从里面搬、别人不上门（修改点 lordera:property/access 可放开）。 */
        private static boolean privateOk(Demand d, Supply s, Channel ch) {
            if (s.npc() != null || s.building() == null || ch == Channel.WORK || !Properties.isPrivate(s.building())) {
                return true;
            }
            return Properties.allows(s.building(), d.npc(), ch == Channel.VISIT ? Properties.Access.Kind.ENTER : Properties.Access.Kind.HAUL);
        }

        /**
         * 谁去搬：没有「搬运工」身份。需求自带的帮手优先（等料的建造者自己去拿，是施工命令的一部分，不打分），
         * 再按策略的分数加上愿不愿意（{@link Consider}）挑附近同一方、能接这个活的人。
         */
        private GdynNpc hauler(DispatchPolicy p, Snapshot snap, Demand d, Supply from) {
            for (GdynNpc h : d.helpers()) {
                if (SupplyDemand.available(h, d.priority(), d.res(), Channel.HAUL) || SupplyDemand.canFetchForSite(h)) {
                    return h;
                }
            }
            GdynNpc best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (GdynNpc n : SupplyDemand.nearby(level, d.pos(), p.haulRange(d), d.side())) {
                if (d.helpers().contains(n) || !SupplyDemand.available(n, d.priority(), d.res(), Channel.HAUL)) {
                    continue;
                }
                Consider c = consider(n, d, from, Channel.HAUL, Consider.Source.FACTION, n.position().distanceTo(from.pos()));
                if (!c.accepted()) {
                    continue;
                }
                double score = p.score(snap, d, n) + c.rankBonus();
                if (score > bestScore) {
                    best = n;
                    bestScore = score;
                }
            }
            return best;
        }

        /** 这件活的任务类型：转换写了的用转换的，否则按渠道（搬运、上工 = 建造）。 */
        private static String workOf(Demand d, Supply s, Channel ch) {
            if (ch == Channel.HAUL) {
                return Work.HAUL;
            }
            if (ch == Channel.VISIT && s.process() != null && s.process().work() != null) {
                return s.process().work();
            }
            if (d.process() != null && d.process().work() != null) {
                return d.process().work();
            }
            return ch == Channel.WORK ? Work.BUILD : null;
        }

        private static Consider consider(GdynNpc who, Demand d, Supply s, Channel ch, Consider.Source source, double distance) {
            return Consider.of(who, workOf(d, s, ch), source, d.process(), d.res(), d.priority(), distance);
        }
    }
}
