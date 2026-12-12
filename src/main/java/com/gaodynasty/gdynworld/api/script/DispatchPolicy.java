package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.api.script.SupplyDemand.Demand;
import com.gaodynasty.gdynworld.api.script.SupplyDemand.Snapshot;
import com.gaodynasty.gdynworld.api.script.SupplyDemand.Supply;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 调度器每一轮用的策略：内置调度器（{@code core:BasicDispatch}）每轮建一份默认的，交给修改点
 * {@code tree:lordera:dispatch/policy}，改写方拿到它、改完返回（和战斗选招的效用选择器一样）：
 * <pre>{@code
 * @Around("tree:lordera:dispatch/policy")
 * public DispatchPolicy mine(ServerLevel level, Orig<DispatchPolicy> orig) {
 *     return orig.call()
 *             .withDemandFilter((snap, d) -> !d.key().startsWith("b:") || ...)          // 不管某些需求
 *             .withSupplyScore((snap, d, s) -> s.building() != null && isDepot(s.building()) ? 32 : 0)   // 偏向仓库
 *             .withOverride((snap, d) -> ...);                                            // 某些需求自己处理
 * }
 * }</pre>
 * 规则：
 * <ul>
 *   <li>需求按 {@link #order} 排（默认急的先），{@link #withDemandFilter} 都过了才处理；</li>
 *   <li>{@link #withOverride} 先跑，返回 true 表示这个需求处理过了，不走默认撮合；</li>
 *   <li>候选供给要过 {@link #withSupplyFilter}，分数 = 加起来的 {@link #withSupplyScore}（默认一条：离得越近越高），取最高的；</li>
 *   <li>渠道按 {@link #channels} 的顺序取第一个两边都接受的；</li>
 *   <li>搬运的人：需求自带的帮手优先，再找 {@link #haulRange} 内（{@code CRITICAL} 用 {@link #criticalHaulRange}）同一方的人，
 *       分数 = 加起来的 {@link #withHaulerScore}（默认离得越近越高）。</li>
 * </ul>
 * 改写是可以累加的：每个 {@code with...} 加一条，不会盖掉别人加的。
 */
public final class DispatchPolicy {
    /** 判断一个需求要不要处理。 */
    @FunctionalInterface
    public interface DemandRule {
        boolean test(Snapshot snap, Demand d);
    }

    /** 一个需求自己处理：返回 true 就不走默认撮合。 */
    @FunctionalInterface
    public interface Override {
        boolean handle(Snapshot snap, Demand d);
    }

    /** 给一对需求、供给打分（加到总分上）；返回 {@code Double.NEGATIVE_INFINITY} 可以排除。 */
    @FunctionalInterface
    public interface SupplyScore {
        double score(Snapshot snap, Demand d, Supply s);
    }

    @FunctionalInterface
    public interface SupplyRule {
        boolean test(Snapshot snap, Demand d, Supply s);
    }

    /** 给一个候选搬运工打分。 */
    @FunctionalInterface
    public interface HaulerScore {
        double score(Snapshot snap, Demand d, GdynNpc hauler);
    }

    private int interval = 20;
    private int heartbeat = 400;
    private int repairCrew = 2;
    private double range = 128, haulRange = 64, criticalHaulRange = 128;
    private List<Channel> channels = List.of(Channel.REMOTE, Channel.WORK, Channel.VISIT, Channel.HAUL);
    private Comparator<Demand> order = Comparator.comparingInt((Demand d) -> -d.priority());
    private final List<DemandRule> demandFilters = new ArrayList<>();
    private final List<Override> overrides = new ArrayList<>();
    private final List<SupplyRule> supplyFilters = new ArrayList<>();
    private final List<SupplyScore> supplyScores = new ArrayList<>();
    private final List<HaulerScore> haulerScores = new ArrayList<>();

    /** 默认策略：急的先，最近的供给，渠道 远程 → 上工 → 上门 → 搬运，最近的搬运工。 */
    public static DispatchPolicy defaults() {
        DispatchPolicy p = new DispatchPolicy();
        p.supplyScores.add((snap, d, s) -> -s.pos().distanceTo(d.pos()));
        p.haulerScores.add((snap, d, h) -> -h.position().distanceTo(d.pos()));
        return p;
    }

    // ---- 数值 ----

    /** 多久全部重算一次（刻）：没有通知的变化（玩家直接改箱子）靠它。 */
    public DispatchPolicy heartbeat(int ticks) {
        heartbeat = Math.max(20, ticks);
        return this;
    }

    public int heartbeat() {
        return heartbeat;
    }

    /** 调度器多久看一次有没有变化（刻）：没变化只比一个数，有变化才撮合。下一轮生效。 */
    public DispatchPolicy interval(int ticks) {
        interval = Math.max(1, ticks);
        return this;
    }

    public int interval() {
        return interval;
    }

    /** 一座坏了的建筑最多同时派几个人修。 */
    public DispatchPolicy repairCrew(int n) {
        repairCrew = Math.max(0, n);
        return this;
    }

    public int repairCrew() {
        return repairCrew;
    }

    /** 找供给方的最远距离（格）。 */
    public DispatchPolicy range(double r) {
        range = Math.max(0, r);
        return this;
    }

    public double range() {
        return range;
    }

    /** 找搬运工的距离（格）：普通的 / {@code CRITICAL} 的。 */
    public DispatchPolicy haulRange(double normal, double critical) {
        haulRange = Math.max(0, normal);
        criticalHaulRange = Math.max(0, critical);
        return this;
    }

    public double haulRange(Demand d) {
        return d.urgency() == Urgency.CRITICAL ? criticalHaulRange : haulRange;
    }

    /** 渠道的优先顺序（取第一个两边都接受的）。不在里面的渠道不用。 */
    public DispatchPolicy channels(Channel... order) {
        channels = List.of(order);
        return this;
    }

    public List<Channel> channels() {
        return channels;
    }

    /** 需求的处理顺序（默认急的先）。 */
    public DispatchPolicy order(Comparator<Demand> c) {
        order = c;
        return this;
    }

    public Comparator<Demand> order() {
        return order;
    }

    // ---- 累加的规则 ----

    public DispatchPolicy withDemandFilter(DemandRule rule) {
        demandFilters.add(rule);
        return this;
    }

    /** 新的先跑（和效用选择器的 withOverride 一样）。 */
    public DispatchPolicy withOverride(Override rule) {
        overrides.add(0, rule);
        return this;
    }

    public DispatchPolicy withSupplyFilter(SupplyRule rule) {
        supplyFilters.add(rule);
        return this;
    }

    public DispatchPolicy withSupplyScore(SupplyScore score) {
        supplyScores.add(score);
        return this;
    }

    public DispatchPolicy withHaulerScore(HaulerScore score) {
        haulerScores.add(score);
        return this;
    }

    /** 去掉默认的「越近越好」打分（只用自己加的）。 */
    public DispatchPolicy clearScores() {
        supplyScores.clear();
        haulerScores.clear();
        return this;
    }

    // ---- 调度器用 ----

    public boolean wants(Snapshot snap, Demand d) {
        for (DemandRule r : demandFilters) {
            if (!r.test(snap, d)) {
                return false;
            }
        }
        return true;
    }

    public boolean overridden(Snapshot snap, Demand d) {
        for (Override r : overrides) {
            if (r.handle(snap, d)) {
                return true;
            }
        }
        return false;
    }

    public boolean allows(Snapshot snap, Demand d, Supply s) {
        for (SupplyRule r : supplyFilters) {
            if (!r.test(snap, d, s)) {
                return false;
            }
        }
        return true;
    }

    public double score(Snapshot snap, Demand d, Supply s) {
        double total = 0;
        for (SupplyScore f : supplyScores) {
            total += f.score(snap, d, s);
        }
        return total;
    }

    public double score(Snapshot snap, Demand d, GdynNpc hauler) {
        double total = 0;
        for (HaulerScore f : haulerScores) {
            total += f.score(snap, d, hauler);
        }
        return total;
    }
}
