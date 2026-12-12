package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.economy.Logistics;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 供需调度的<b>机制</b>：收集需求和供给、查余量、执行一次撮合的结果（转运、上工、上门、搬运）。
 * <p>
 * <b>通知式</b>：核心每个维度记一本账，来源（建筑、工地、NPC）状态变了才标脏——库存经 {@code Stock} 存取、完整度、住户、归属、
 * NPC 数据列、NPC 空下来、工地开始 / 停止等料、行为树需求节点、需求上报都会自动通知。{@link #collect} 只重算脏的来源，
 * {@link #version} 没变就说明什么都没变，调度器可以直接跳过这一轮。脚本的转换（{@code processes}）依赖别的状态
 * （比如时间）时自己调 {@link #touch}。玩家直接改箱子这类没有通知的变化，靠调度器自己隔一段时间 {@link #refreshAll}。
 * <b>怎么配对、派谁、多久一次</b>是策略，不在核心里：内置规则脚本 {@code core:BasicDispatch} 写了默认的调度器
 * （每个维度一个 {@link Coordinator}），附属可以在修改点 {@code tree:lordera:dispatch/policy} 改它的 {@link DispatchPolicy}，
 * 或者关掉它、换成自己的调度器。关掉以后核心不会自己派任何单。
 * <p>
 * 执行动作都按调用方的 {@link Coordinator} 派单（带回执、按优先级和 NPC 手上的事比、授权给别的上层的不派）。
 */
public final class SupplyDemand {
    private SupplyDemand() {}

    /**
     * 一个需求：谁要（{@code key}：{@code b:} 建筑、{@code s:} 工地、{@code n:} NPC 脚本、{@code r:} 常驻上报）、哪一方、要什么、要多少、多急、
     * 接受哪些渠道、在哪。{@code process} 是要它的那条转换（修理、工地的料没有），{@code cause} 是这份急迫从下游哪种资源传上来的
     * （没传是 null）。{@code helpers} 是能替它跑腿的人（工地上等料的建造者、要东西的 NPC 自己）。
     */
    public record Demand(String key, String side, Res res, long amount, int priority, Set<Channel> channels,
                         @Nullable Process process, @Nullable Res cause, Vec3 pos, @Nullable BuildingInstance building,
                         @Nullable GdynNpc npc, List<GdynNpc> helpers) {
        /** 在哪：NPC 的需求读它现在的位置（快照可能是几秒前收的，人走开了要立刻按新位置算距离）。 */
        @Override
        public Vec3 pos() {
            return npc != null && !npc.isRemoved() ? npc.position() : pos;
        }

        public Urgency urgency() {
            return Urgency.of(priority);
        }

        /** 换一个急迫程度（上游传递用）。 */
        public Demand withPriority(int p, @Nullable Res from) {
            return new Demand(key, side, res, amount, p, channels, process, from, pos, building, npc, helpers);
        }
    }

    /**
     * 一个供给：哪座建筑或哪个 NPC、哪一方、给什么、多少、用哪些渠道、上门时怎么服务、给不给别的阵营、来自哪条转换（共享仓储没有）、在哪。
     */
    public record Supply(@Nullable BuildingInstance building, @Nullable GdynNpc npc, String side, Res res, long amount,
                         Set<Channel> channels, @Nullable Process.Service service, boolean forAnyone,
                         @Nullable Process process, Vec3 pos) {
        /** 在哪：NPC 提供的读它现在的位置。 */
        @Override
        public Vec3 pos() {
            return npc != null && !npc.isRemoved() ? npc.position() : pos;
        }

        /** 供给方的 ID（已分出去的量按它记）。 */
        public UUID id() {
            return building != null ? building.id() : npc.getUUID();
        }
    }

    /** 这一轮收集到的需求和供给（供给按资源分好）。 */
    public record Snapshot(ServerLevel level, List<Demand> demands, Map<Res, List<Supply>> supplies) {
        /** 某种资源的全部供给。 */
        public List<Supply> supplies(Res res) {
            return supplies.getOrDefault(res, List.of());
        }

        public boolean empty() {
            return demands.isEmpty() || supplies.isEmpty();
        }
    }

    /**
     * 收集一轮：建筑和 NPC 脚本的转换（{@code processes}）、肯共享的仓储、坏了的建筑（每座要 {@code repairCrew} 个人修，减掉已经在修的）、
     * 有人等料的工地、行为树里的需求节点、常驻需求子树的上报。需求的急迫沿转换图往上游传。
     */
    public static Snapshot collect(ServerLevel level, int repairCrew) {
        return Logistics.collect(level, repairCrew);
    }

    /** 这座建筑的需求 / 供给可能变了：下次收集时重算它。 */
    public static void touch(BuildingInstance b) {
        Logistics.touch(b);
    }

    /** 这个 NPC 的需求 / 供给可能变了。 */
    public static void touch(GdynNpc npc) {
        Logistics.touch(npc);
    }

    /** 下次收集全部重算（保底）。 */
    public static void refreshAll(ServerLevel level) {
        Logistics.refreshAll(level);
    }

    /** 变化计数：和上次一样就是什么都没变（来源、在途的量、需求节点、上报都算）。 */
    public static long version(ServerLevel level) {
        return Logistics.version(level);
    }

    /** 这个需求还缺多少（减掉已经在路上的）。 */
    public static long wanted(ServerLevel level, Demand d) {
        return Logistics.wanted(level, d);
    }

    /** 这个供给还剩多少能分（减掉已经分给别人的，增量记账）。 */
    public static long remaining(ServerLevel level, Supply s) {
        return Logistics.remaining(level, s);
    }

    /** 两边都接受这个渠道、而且这个渠道对这对需求和供给成立（远程要两座建筑和库存资源，上工要 NPC 供给和建筑需求……）。 */
    public static boolean accepts(Demand d, Supply s, Channel ch) {
        return Logistics.accepts(d, s, ch);
    }

    /**
     * 这个 NPC 能不能接一个优先级为 {@code priority} 的活：不在听令、手上没有玩家命令、没在取工地的料、
     * 没授权给别的上层、比手上自主在做的急、它的脚本不拒绝（{@code NpcScript.acceptsJob}）。
     */
    public static boolean available(GdynNpc npc, int priority, Res res, Channel ch) {
        return Logistics.available(npc, priority, res, ch);
    }

    /** 在工地上等料的建造者：可以替工地去拿料（手上是施工命令，不算自主）。 */
    public static boolean canFetchForSite(GdynNpc npc) {
        return Logistics.canFetchForSite(npc);
    }

    /** 上门失败后还在退避（失败一次退避时间翻倍）。 */
    public static boolean backingOff(GdynNpc npc) {
        return Logistics.backingOff(npc);
    }

    /** 附近同一方的 NPC（只查这个范围，不扫全部）。 */
    public static List<GdynNpc> nearby(ServerLevel level, Vec3 pos, double range, String side) {
        return Logistics.nearby(level, pos, range, side);
    }

    // ---- 执行 ----

    /** 远程：两座建筑的库存当场转过去（先确认拿得出、放得进，守恒）。返回实际转了多少。 */
    public static long transfer(Demand d, Supply s, long amount) {
        return Logistics.transfer(d, s, amount);
    }

    /** 缺人需求（{@link Res#isStaff}）：这个人能不能去补（阵营、私宅、建筑脚本、退避都看）。 */
    public static boolean canStaff(GdynNpc npc, Demand d) {
        return Logistics.canStaff(npc, d);
    }

    /** 缺人需求：派这个人去入职（进建筑占这个职位）。路上的人从 {@link #wanted} 里扣掉；没进去会退避一阵。 */
    public static boolean staff(Coordinator by, GdynNpc worker, Demand d, @Nullable String work) {
        return Logistics.staff(by, worker, d, work);
    }

    /** 上工：派这个人去修需求方那座建筑（把缺的方块做成工地，料照常走工地的需求）。 */
    public static boolean repair(Coordinator by, GdynNpc worker, Demand d) {
        return Logistics.repair(by, worker, d);
    }

    /** 上门：要服务的 NPC 自己去供给方那座建筑（同一座建筑同一种服务是一个分组）。 */
    public static boolean visit(Coordinator by, Demand d, Supply s, long amount) {
        return Logistics.visit(by, d, s, amount);
    }

    /**
     * 搬运：派 {@code hauler} 从供给方拿 {@code amount} 个，送到需求方（建筑放进去；NPC 要的交到他手上；
     * 工地的料等料的建造者自己拿、别人拿的交给最近的建造者）。按背包放得下的量。
     */
    public static boolean haul(Coordinator by, Demand d, Supply s, GdynNpc hauler, long amount) {
        return Logistics.haul(by, d, s, hauler, amount);
    }
}
