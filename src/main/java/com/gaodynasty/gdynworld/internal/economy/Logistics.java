package com.gaodynasty.gdynworld.internal.economy;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Coordinator;
import com.gaodynasty.gdynworld.api.script.Process;
import com.gaodynasty.gdynworld.api.script.Processes;
import com.gaodynasty.gdynworld.api.script.Urgency;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.SupplyDemand.Demand;
import com.gaodynasty.gdynworld.api.script.SupplyDemand.Snapshot;
import com.gaodynasty.gdynworld.api.script.SupplyDemand.Supply;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.BuildingStorage;
import com.gaodynasty.gdynworld.internal.exec.Groups;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.task.BuildOrder;
import com.gaodynasty.gdynworld.internal.npc.task.BuildTask;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 供需调度的机制（{@link com.gaodynasty.gdynworld.api.script.SupplyDemand} 的实现）：收集、余量记账、执行。
 * 没有任何撮合策略——谁配谁、派谁、多久一次都由调度器脚本决定（内置 {@code core:BasicDispatch}）。
 */
public final class Logistics {
    /** 上门失败后的退避（刻），每失败一次翻倍。 */
    private static final int VISIT_BACKOFF = 200;

    /** 工地上等料的建造者的取料信箱（他们在做施工命令，不走自主决策，由施工任务自己来取）。 */
    private static final Map<UUID, Node> SITE_FETCH = new HashMap<>();
    /** 上门失败的退避：NPC → (到哪一刻之前不配, 连续失败次数)。 */
    private static final Map<UUID, long[]> BACKOFF = new HashMap<>();

    private Logistics() {}

    // ---- 状态查询 ----

    public static boolean available(GdynNpc n, int priority, Res res, Channel channel) {
        return n.freeToReact() && !SITE_FETCH.containsKey(n.getUUID())
                && com.gaodynasty.gdynworld.internal.exec.Authority.get((ServerLevel) n.level()).holder(n.getUUID()) == null   // 授权给别的上层的不派
                && com.gaodynasty.gdynworld.api.script.Autonomy.beats(priority, n.taskPriority())
                && ScriptRuntime.acceptsJob(n, res, channel);
    }

    public static boolean canFetchForSite(GdynNpc npc) {
        return !SITE_FETCH.containsKey(npc.getUUID()) && Groups.memberNode(npc, BuildTask.class) instanceof BuildTask bt && bt.waitingForMaterial();
    }

    /** 工地上等料的建造者在自己的施工任务里领取料活（是施工的一部分）。 */
    @Nullable
    public static Node takeForSite(GdynNpc npc) {
        return SITE_FETCH.remove(npc.getUUID());
    }

    /** 上门失败（VisitTask 调）。 */
    static void visitFailed(GdynNpc npc) {
        long[] b = BACKOFF.computeIfAbsent(npc.getUUID(), k -> new long[2]);
        b[1] = Math.min(b[1] + 1, 6);
        b[0] = npc.level().getGameTime() + (VISIT_BACKOFF << (b[1] - 1));
    }

    public static boolean backingOff(GdynNpc npc) {
        long[] b = BACKOFF.get(npc.getUUID());
        return b != null && npc.level().getGameTime() < b[0];
    }

    public static List<GdynNpc> nearby(ServerLevel level, Vec3 pos, double range, String side) {
        return level.getEntitiesOfClass(GdynNpc.class, new AABB(pos, pos).inflate(range),
                e -> e.isAlive() && side.equals(e.ownerKey()) && e.position().distanceToSqr(pos) <= range * range);
    }

    /** 去入职路上的人：建筑 ID + 职位 → NPC。 */
    private static final Map<String, java.util.Set<UUID>> STAFFING = new HashMap<>();

    private static String staffKey(BuildingInstance b, String role) {
        return b.id() + "|" + role;
    }

    public static long wanted(ServerLevel level, Demand d) {
        if (d.res().isStaff() && d.building() != null) {
            return d.amount() - STAFFING.getOrDefault(staffKey(d.building(), d.res().staffRole()), java.util.Set.of()).size();
        }
        var g = Groups.get(level).find("lordera:haul", List.of(d.key(), d.res()));
        return d.amount() - (g instanceof Jobs.Planned p ? p.inFlight() : 0);
    }

    public static long remaining(ServerLevel level, Supply s) {
        return s.amount() - Jobs.committed(level, s.id(), s.res());
    }

    public static boolean accepts(Demand d, Supply s, Channel ch) {
        var a = d.channels();
        var b = s.channels();
        if (!a.contains(ch) || !b.contains(ch)) {
            return false;
        }
        if (d.building() != null && s.building() == d.building()) {
            return false;   // 自己给自己
        }
        if (!s.forAnyone() && (d.side().isEmpty() || !d.side().equals(s.side()))) {
            return false;   // 只给自己这一方
        }
        return switch (ch) {
            case REMOTE -> d.building() != null && s.building() != null && s.res().isStock();
            case WORK -> s.npc() != null && d.building() != null && Res.CONSTRUCTION.equals(d.res());
            case VISIT -> s.npc() == null && d.npc() != null && s.building() != null && s.service() != null;
            case HAUL -> s.npc() == null && s.building() != null && s.res().kind() == Res.Kind.ITEM;
        };
    }

    // ---- 账本：通知式收集 ----

    /**
     * 每个维度一本账：来源（{@code b:} 建筑、{@code s:} 工地、{@code n:} NPC、{@code board}、{@code reports}）→ 它的需求和供给。
     * 状态变化时标脏（{@link #touch}），收集时只重算脏的来源；没变过就直接用上次的快照。
     */
    private static final class Ledger {
        final Map<String, List<Demand>> demands = new HashMap<>();
        final Map<String, List<Supply>> supplies = new HashMap<>();
        /** 转换图：来源 → 它的转换；资源 → 产它 / 要它的来源。来源重算时整份换掉。 */
        final Map<String, List<Processes.Node>> procs = new HashMap<>();
        final Map<Res, java.util.Set<String>> producers = new HashMap<>();
        final Map<Res, java.util.Set<String>> consumers = new HashMap<>();
        final java.util.Set<String> dirty = new java.util.HashSet<>();
        boolean all = true;
        int repairCrew = -1;
        long version, boardSeen = -1, reportSeen = -1, snapVersion = -1;
        Snapshot snap;
    }

    private static final Map<ServerLevel, Ledger> LEDGERS = PerLevel.map();

    private static Ledger ledger(ServerLevel level) {
        return LEDGERS.computeIfAbsent(level, k -> new Ledger());
    }

    private static void touch(ServerLevel level, String key) {
        Ledger l = ledger(level);
        l.dirty.add(key);
        l.version++;
    }

    /** 建筑的需求 / 供给可能变了（库存、完整度、住户、脚本自己说的）。 */
    public static void touch(BuildingInstance b) {
        if (b.level() instanceof ServerLevel level) {
            touch(level, "b:" + b.id());
        }
    }

    /** NPC 的需求 / 供给可能变了，或者空下来了。 */
    public static void touch(GdynNpc npc) {
        if (npc.level() instanceof ServerLevel level) {
            touch(level, "n:" + npc.getUUID());
        }
    }

    /** 工地开始 / 停止等料、有人加入或离开。 */
    public static void touchSite(ServerLevel level, UUID site, @Nullable UUID building) {
        touch(level, "s:" + site);
        if (building != null) {
            touch(level, "b:" + building);   // 修理人数跟着变
        }
    }

    /** 已分出去的量变了：不用重算来源，只让调度器知道该再撮合一次。 */
    static void bump(ServerLevel level) {
        ledger(level).version++;
    }

    /** 下次收集全部重算（保底心跳，玩家直接改箱子这类没有通知的变化靠它）。 */
    public static void refreshAll(ServerLevel level) {
        Ledger l = ledger(level);
        l.all = true;
        l.version++;
    }

    /** 变化计数：和上次一样就是什么都没变。 */
    public static long version(ServerLevel level) {
        return ledger(level).version + SupplyDemandBoard.version()
                + com.gaodynasty.gdynworld.internal.exec.Reports.get(level).version(com.gaodynasty.gdynworld.internal.exec.Reports.NEED);
    }

    public static Snapshot collect(ServerLevel level, int repairCrew) {
        Ledger l = ledger(level);
        if (repairCrew != l.repairCrew) {
            l.repairCrew = repairCrew;
            l.all = true;
        }
        boolean changed = refresh(level, l);
        if (!changed && l.snap != null) {
            return l.snap;
        }
        List<Demand> demands = new ArrayList<>();
        Map<Res, List<Supply>> byRes = new HashMap<>();
        l.demands.values().forEach(demands::addAll);
        l.supplies.values().forEach(list -> list.forEach(s -> byRes.computeIfAbsent(s.res(), k -> new ArrayList<>()).add(s)));
        propagate(demands);
        return l.snap = new Snapshot(level, demands, byRes);
    }

    /** 重算标脏的来源（转换图跟着更新）。返回有没有变化。 */
    private static boolean refresh(ServerLevel level, Ledger l) {
        Factions factions = Factions.get(level.getServer());
        boolean changed = false;
        if (l.all) {
            l.all = false;
            l.dirty.clear();
            l.demands.clear();
            l.supplies.clear();
            l.procs.clear();
            l.producers.clear();
            l.consumers.clear();
            for (BuildingInstance b : BuildingManager.get(level).all()) {
                building(level, factions, l, b);
            }
            for (var site : WorkSites.get(level).all()) {
                if (site instanceof BuildOrder o) {
                    site(level, factions, l, o);
                }
            }
            for (GdynNpc npc : level.getEntities(com.gaodynasty.gdynworld.internal.registry.GdynEntities.NPC.get(), e -> e.isAlive())) {
                npc(l, npc);
            }
            l.boardSeen = -1;
            l.reportSeen = -1;
            changed = true;
        } else if (!l.dirty.isEmpty()) {
            for (String key : l.dirty) {
                l.demands.remove(key);
                l.supplies.remove(key);
                unindex(l, key);
                UUID id = UUID.fromString(key.substring(2));
                switch (key.charAt(0)) {
                    case 'b' -> {
                        BuildingInstance b = BuildingManager.get(level).get(id);
                        if (b != null) {
                            building(level, factions, l, b);
                        }
                    }
                    case 's' -> {
                        if (WorkSites.get(level).get(id) instanceof BuildOrder o) {
                            site(level, factions, l, o);
                        }
                    }
                    case 'n' -> {
                        if (level.getEntity(id) instanceof GdynNpc npc && npc.isAlive()) {
                            npc(l, npc);
                        }
                    }
                    default -> {}
                }
            }
            l.dirty.clear();
            changed = true;
        }
        long board = SupplyDemandBoard.version();
        if (board != l.boardSeen) {
            l.boardSeen = board;
            board(level, factions, l);
            changed = true;
        }
        var reports = com.gaodynasty.gdynworld.internal.exec.Reports.get(level);
        long rv = reports.version(com.gaodynasty.gdynworld.internal.exec.Reports.NEED);
        if (rv != l.reportSeen) {
            l.reportSeen = rv;
            reports(level, l, reports);
            changed = true;
        }
        return changed;
    }

    // ---- 转换图 ----

    /** 急迫沿转换图往上游传：要某条转换产出的人越急，它缺的输入也跟着急（每层降一点，最多 4 层）。 */
    private static void propagate(List<Demand> demands) {
        Map<Res, Integer> top = new HashMap<>();
        for (Demand d : demands) {
            top.merge(d.res(), d.priority(), Math::max);
        }
        for (int layer = 0; layer < 4; layer++) {
            boolean changed = false;
            for (int i = 0; i < demands.size(); i++) {
                Demand d = demands.get(i);
                if (d.process() == null) {
                    continue;
                }
                int best = d.priority();
                Res from = null;
                for (Res out : d.process().outputs().keySet()) {
                    Integer p = top.get(out);
                    if (p != null && p - 1 > best) {
                        best = p - 1;
                        from = out;
                    }
                }
                if (from != null) {
                    demands.set(i, d.withPriority(best, from));
                    top.merge(d.res(), best, Math::max);
                    changed = true;
                }
            }
            if (!changed) {
                return;
            }
        }
    }

    private static void index(Ledger l, String key, List<Processes.Node> nodes) {
        if (nodes.isEmpty()) {
            return;
        }
        l.procs.put(key, nodes);
        for (Processes.Node n : nodes) {
            n.process().outputs().keySet().forEach(r -> l.producers.computeIfAbsent(r, k -> new java.util.HashSet<>()).add(key));
            n.process().inputs().keySet().forEach(r -> l.consumers.computeIfAbsent(r, k -> new java.util.HashSet<>()).add(key));
        }
    }

    private static void unindex(Ledger l, String key) {
        List<Processes.Node> old = l.procs.remove(key);
        if (old == null) {
            return;
        }
        for (Processes.Node n : old) {
            n.process().outputs().keySet().forEach(r -> drop(l.producers, r, key));
            n.process().inputs().keySet().forEach(r -> drop(l.consumers, r, key));
        }
    }

    private static void drop(Map<Res, java.util.Set<String>> idx, Res r, String key) {
        var set = idx.get(r);
        if (set != null && set.remove(key) && set.isEmpty()) {
            idx.remove(r);
        }
    }

    public static List<Processes.Node> producers(ServerLevel level, Res res) {
        return query(level, res, true);
    }

    public static List<Processes.Node> consumers(ServerLevel level, Res res) {
        return query(level, res, false);
    }

    private static List<Processes.Node> query(ServerLevel level, Res res, boolean out) {
        Ledger l = ledger(level);
        if (refresh(level, l)) {
            l.snap = null;
        }
        List<Processes.Node> result = new ArrayList<>();
        for (String key : (out ? l.producers : l.consumers).getOrDefault(res, java.util.Set.of())) {
            for (Processes.Node n : l.procs.getOrDefault(key, List.of())) {
                if ((out ? n.process().outputs() : n.process().inputs()).containsKey(res)) {
                    result.add(n);
                }
            }
        }
        return result;
    }

    public static List<Processes.Node> allProcesses(ServerLevel level) {
        Ledger l = ledger(level);
        if (refresh(level, l)) {
            l.snap = null;
        }
        List<Processes.Node> out = new ArrayList<>();
        l.procs.values().forEach(out::addAll);
        return out;
    }

    /** 这座建筑最近一次收集到的转换。 */
    public static List<Process> processesOf(BuildingInstance b) {
        if (!(b.level() instanceof ServerLevel level)) {
            return List.of();
        }
        Ledger l = ledger(level);
        if (refresh(level, l)) {
            l.snap = null;
        }
        List<Process> out = new ArrayList<>();
        for (Processes.Node n : l.procs.getOrDefault("b:" + b.id(), List.of())) {
            out.add(n.process());
        }
        return out;
    }

    /**
     * 一个来源的转换变成需求和供给：输入缺 {@code 每次 × runs - 手上有}；状态 / 服务 / 劳动产出按凑得齐的次数给；
     * 库存产出按建筑里实际有的给（{@code stockOut} 收集，调用方统一加，免得和共享仓储重复）。
     * 在这里做的生产只有正在做的那条对外要原料。
     */
    private static void convert(ServerLevel level, String key, String side, Vec3 pos, @Nullable BuildingInstance b, @Nullable GdynNpc npc,
                                Process p, List<Demand> demands, List<Supply> supplies, @Nullable Map<Res, Process> stockOut) {
        if (p.runs() <= 0) {
            return;
        }
        long feasible = p.runs();
        for (var e : p.inputs().entrySet()) {
            if (e.getKey().isStock() && e.getValue() > 0) {
                feasible = Math.min(feasible, held(level, b, npc, e.getKey()) / e.getValue());
            }
        }
        boolean asks = b == null || !p.madeHere() || com.gaodynasty.gdynworld.api.script.Production.isCurrent(b, p);
        if (asks) {
            List<GdynNpc> helpers = npc != null ? List.of(npc) : List.of();
            for (var e : p.inputs().entrySet()) {
                long gap = e.getValue() * p.runs() - (e.getKey().isStock() ? held(level, b, npc, e.getKey()) : 0);
                if (gap > 0) {
                    demands.add(new Demand(key, side, e.getKey(), gap, p.priority(), p.inChannels(e.getKey()), p, null, pos, b, npc, helpers));
                }
            }
        }
        for (var e : p.outputs().entrySet()) {
            Res r = e.getKey();
            if (r.isStock()) {
                if (stockOut != null) {
                    stockOut.putIfAbsent(r, p);
                }
            } else if (e.getValue() * feasible > 0) {
                supplies.add(new Supply(b, npc, side, r, e.getValue() * feasible, p.outChannels(r), p.service(), p.forAnyone(), p, pos));
            }
        }
    }

    /** 手上有多少：建筑按库存，NPC 按背包（只算物品）。 */
    private static long held(ServerLevel level, @Nullable BuildingInstance b, @Nullable GdynNpc npc, Res res) {
        if (b != null) {
            return Stock.amount(level, b, res);
        }
        Item item = res.asItem();
        return npc != null && item != null ? Stock.itemCount(npc.backpack(), item) : 0;
    }

    private static void put(Ledger l, String key, List<Demand> d, List<Supply> s) {
        if (!d.isEmpty()) {
            l.demands.put(key, d);
        }
        if (!s.isEmpty()) {
            l.supplies.put(key, s);
        }
    }

    /** 一座建筑：坏了要修、肯共享的仓储、脚本的转换。 */
    private static void building(ServerLevel level, Factions factions, Ledger l, BuildingInstance b) {
        String side = b.ownerKey(factions);
        side = side != null ? side : "";
        Vec3 pos = Vec3.atCenterOf(b.bounds().getCenter());
        List<Demand> demands = new ArrayList<>();
        List<Supply> supplies = new ArrayList<>();
        if (b.activated() && !b.demolishing() && b.completeness() < 0.9999F) {
            int running = 0;
            for (var site : WorkSites.get(level).all()) {
                if (site instanceof BuildOrder o && b.id().equals(o.building()) && !o.isFinished()) {
                    running = o.workerIds().size();
                }
            }
            int wanted = l.repairCrew - running;
            if (wanted > 0) {
                demands.add(new Demand("b:" + b.id(), side, Res.CONSTRUCTION, wanted, Urgency.NORMAL.priority, java.util.EnumSet.of(Channel.WORK),
                        null, null, pos, b, null, List.of()));
            }
        }
        if (b.functional() && !b.demolishing()) {
            Map<Res, Long> shared = new LinkedHashMap<>();
            if (ScriptRuntime.shareStorage(level, b)) {
                var inv = BuildingStorage.of(level, b);
                for (int i = 0; i < inv.getSlots(); i++) {
                    ItemStack s = inv.getStackInSlot(i);
                    if (!s.isEmpty()) {
                        shared.merge(Res.item(s.getItem()), (long) s.getCount(), Long::sum);
                    }
                }
            }
            for (var e : shared.entrySet()) {
                supplies.add(new Supply(b, null, side, e.getKey(), e.getValue(), java.util.EnumSet.of(Channel.HAUL), null, false, null, pos));
            }
            Processes procs = new Processes();
            ScriptRuntime.buildingProcesses(level, b, procs);
            Map<Res, Process> stockOut = new LinkedHashMap<>();
            List<Processes.Node> nodes = new ArrayList<>();
            Map<String, Process> staffed = new LinkedHashMap<>();
            for (Process p : procs.list()) {
                nodes.add(new Processes.Node("b:" + b.id(), b, null, p));
                convert(level, "b:" + b.id(), side, pos, b, null, p, demands, supplies, stockOut);
                if (p.madeHere() && p.role() != null && p.runs() > 0) {
                    staffed.putIfAbsent(p.role(), p);
                }
            }
            for (var e : staffed.entrySet()) {   // 在这里做的生产要有人在岗：按职位空位发缺人需求
                long gap = com.gaodynasty.gdynworld.internal.building.Housing.capacity(level, b, e.getKey()) - com.gaodynasty.gdynworld.internal.building.Housing.occupants(b, e.getKey());
                if (gap > 0) {
                    Process p = e.getValue();
                    demands.add(new Demand("b:" + b.id(), side, Res.staff(e.getKey()), gap, p.priority(), java.util.EnumSet.of(Channel.WORK),
                            p, null, pos, b, null, List.of()));
                }
            }
            for (var e : stockOut.entrySet()) {   // 产出的库存：按实际有的给（共享仓储已经给过的不重复）
                long n = shared.containsKey(e.getKey()) ? 0 : Stock.amount(level, b, e.getKey());
                Process p = e.getValue();
                if (n > 0) {
                    supplies.add(new Supply(b, null, side, e.getKey(), n, p.outChannels(e.getKey()), null, p.forAnyone(), p, pos));
                }
            }
            index(l, "b:" + b.id(), nodes);
        }
        put(l, "b:" + b.id(), demands, supplies);
    }

    /** 工地：还缺的料，只在有人等料时算；等料的建造者是帮手（自己去拿）。 */
    private static void site(ServerLevel level, Factions factions, Ledger l, BuildOrder order) {
        if (order.isFinished()) {
            return;
        }
        List<GdynNpc> waiting = new ArrayList<>();
        for (int id : order.workerIds()) {
            if (level.getEntity(id) instanceof GdynNpc w && Groups.memberNode(w, BuildTask.class) instanceof BuildTask bt && bt.waitingForMaterial()) {
                waiting.add(w);
            }
        }
        if (waiting.isEmpty()) {
            return;
        }
        BuildingInstance home = order.building() != null ? BuildingManager.get(level).get(order.building()) : null;
        String side = home != null && home.ownerKey(factions) != null ? home.ownerKey(factions) : waiting.get(0).ownerKey();
        Vec3 pos = waiting.get(0).position();
        List<Demand> demands = new ArrayList<>();
        for (var e : order.materials()) {
            long missing = e.need() - e.have();
            if (missing > 0) {
                demands.add(new Demand("s:" + order.id(), side, Res.item(e.item()), missing, Urgency.HIGH.priority, java.util.EnumSet.of(Channel.HAUL),
                        null, null, pos, null, null, List.copyOf(waiting)));
            }
        }
        put(l, "s:" + order.id(), demands, List.of());
    }

    /** NPC 脚本的转换：它要的和它能出的劳动（忙不忙撮合时用 {@link #available} 判断，不用为忙闲重算）。 */
    private static void npc(Ledger l, GdynNpc npc) {
        List<Demand> demands = new ArrayList<>();
        List<Supply> supplies = new ArrayList<>();
        Processes procs = new Processes();
        ScriptRuntime.npcProcesses(npc, procs);
        String key = "n:" + npc.getUUID();
        List<Processes.Node> nodes = new ArrayList<>();
        for (Process p : procs.list()) {
            nodes.add(new Processes.Node(key, null, npc, p));
            convert((ServerLevel) npc.level(), key, npc.ownerKey(), npc.position(), null, npc, p, demands, supplies, null);
        }
        index(l, key, nodes);
        put(l, key, demands, supplies);
    }

    /** 行为树里正在跑的需求节点：缺口 = 声明的量 - 实际库存。 */
    private static void board(ServerLevel level, Factions factions, Ledger l) {
        List<Demand> demands = new ArrayList<>();
        for (SupplyDemandBoard.Decl decl : SupplyDemandBoard.snapshot(level)) {
            if (decl.dir() != SupplyDemandBoard.Dir.NEED) {
                continue;
            }
            long gap = decl.amount() - Stock.amount(level, decl.owner(), decl.res());
            if (gap > 0) {
                String side = decl.owner().ownerKey(factions);
                demands.add(new Demand("b:" + decl.owner().id(), side != null ? side : "", decl.res(), gap, decl.urgency().priority, decl.channels(),
                        null, null, Vec3.atCenterOf(decl.owner().bounds().getCenter()), decl.owner(), null, List.of()));
            }
        }
        l.demands.remove("board");
        put(l, "board", demands, List.of());
    }

    /** 常驻需求子树发布的公开上报。 */
    private static void reports(ServerLevel level, Ledger l, com.gaodynasty.gdynworld.internal.exec.Reports reports) {
        List<Demand> demands = new ArrayList<>();
        for (var r : reports.of(com.gaodynasty.gdynworld.internal.exec.Reports.NEED)) {
            if (r.data() instanceof Process p && level.getEntity(r.owner()) instanceof GdynNpc npc && npc.isAlive()) {
                convert(level, "r:" + r.id(), npc.ownerKey(), npc.position(), null, npc, p, demands, new ArrayList<>(), null);
            }
        }
        l.demands.remove("reports");
        put(l, "reports", demands, List.of());
    }

    // ---- 执行 ----

    public static long transfer(Demand d, Supply s, long amount) {
        if (!accepts(d, s, Channel.REMOTE) || amount <= 0) {
            return 0;
        }
        ServerLevel level = (ServerLevel) d.building().level();
        Res res = d.res();
        long can = Math.min(Stock.extract(level, s.building(), res, amount, true), Stock.insert(level, d.building(), res, amount, true));
        if (can <= 0) {
            return 0;
        }
        long got = Stock.extract(level, s.building(), res, can, false);
        Stock.insert(level, d.building(), res, got, false);   // 两边都会经 Stock 标脏
        return got;
    }

    /** 这个人能不能去补这个缺人需求（阵营、私宅、建筑脚本、退避都看）。 */
    public static boolean canStaff(GdynNpc npc, Demand d) {
        BuildingInstance b = d.building();
        return b != null && d.res().isStaff() && !backingOff(npc) && npc.level() instanceof ServerLevel level
                && com.gaodynasty.gdynworld.internal.building.Housing.canEnter(level, b, npc, d.res().staffRole());
    }

    /** 派这个人去入职（进建筑、占这个职位）。没进去（走不到、满了、被拒）就退避一阵。 */
    public static boolean staff(Coordinator by, GdynNpc worker, Demand d, @Nullable String work) {
        if (!canStaff(worker, d)) {
            return false;
        }
        String role = d.res().staffRole();
        String key = staffKey(d.building(), role);
        UUID id = worker.getUUID();
        Node node = new com.gaodynasty.gdynworld.internal.npc.ai.Wrap(new com.gaodynasty.gdynworld.internal.npc.task.EnterBuildingTask(d.building().id(), role)) {
            @Override
            public void stop(GdynNpc npc) {
                super.stop(npc);
                java.util.Set<UUID> s = STAFFING.get(key);
                if (s != null && s.remove(id) && s.isEmpty()) {
                    STAFFING.remove(key);
                }
                if (!npc.isRemoved()) {
                    visitFailed(npc);   // 还在外面 = 没进去：退避，别下一轮又派他
                }
            }
        };
        STAFFING.computeIfAbsent(key, k -> new java.util.HashSet<>()).add(id);
        if (by.dispatch(worker, com.gaodynasty.gdynworld.internal.exec.Branch.<GdynNpc>of(node).work(work), d.priority()) == null) {
            java.util.Set<UUID> s = STAFFING.get(key);
            if (s != null && s.remove(id) && s.isEmpty()) {
                STAFFING.remove(key);
            }
            return false;
        }
        return true;
    }

    public static boolean repair(Coordinator by, GdynNpc worker, Demand d) {
        if (d.building() == null || !Res.CONSTRUCTION.equals(d.res())) {
            return false;
        }
        BuildOrder order = com.gaodynasty.gdynworld.internal.building.BuildingPlacement.repairOrder(by.level(), d.building());
        return order != null && by.assign(worker, order, d.priority(), com.gaodynasty.gdynworld.api.script.Work.BUILD);   // 工地是分组：按 ID 加入（加入时工地和建筑标脏）
    }

    public static boolean visit(Coordinator by, Demand d, Supply s, long amount) {
        GdynNpc npc = d.npc();
        if (!accepts(d, s, Channel.VISIT) || amount <= 0 || backingOff(npc)) {
            return false;
        }
        Jobs.Planned job = Jobs.visit(Groups.get(by.level()), s.building(), d.res(), s.service());
        job.plan(npc, new Jobs.Share(s.id(), s.building(), amount));
        if (!by.assign(npc, job, d.priority(), s.process() != null ? s.process().work() : null)) {
            job.unplan(npc.getUUID());
            return false;
        }
        return true;
    }

    public static boolean haul(Coordinator by, Demand d, Supply s, GdynNpc hauler, long amount) {
        Item item = d.res().asItem();
        if (item == null || amount <= 0 || !accepts(d, s, Channel.HAUL)) {
            return false;
        }
        ServerLevel level = by.level();
        long fits = Stock.insertItems(hauler.backpack(), item, Math.min(amount, Integer.MAX_VALUE), true);
        if (fits <= 0) {
            return false;
        }
        UUID to = d.building() != null ? d.building().id() : null; // 工地 / NPC 自己用：拿到背包里就行
        Jobs.Planned job = Jobs.haul(Groups.get(level), d.key(), d.res(), item, to);
        job.plan(hauler, new Jobs.Share(s.id(), s.building(), fits));
        Runnable done = () -> job.unplan(hauler.getUUID());
        if (d.helpers().contains(hauler) && d.building() == null && d.npc() == null) {
            // 等料的建造者：放进取料信箱，施工任务自己来取；拿完从搬运任务里清掉他那份
            SITE_FETCH.put(hauler.getUUID(), new HaulTask(level, s.building(), item, (int) fits, null, null, done));
            return true;
        }
        // 送到哪：建筑的进建筑；NPC 自己要的交到他手上（本人来取就是放自己背包）；工地的料交给最近的建造者
        GdynNpc handTo = d.building() != null ? null : d.npc() != null ? (d.npc() != hauler ? d.npc() : null) : nearest(d.helpers(), hauler);
        if (handTo != null) {
            if (by.dispatch(hauler, com.gaodynasty.gdynworld.internal.exec.Branch.<GdynNpc>of(new HaulTask(level, s.building(), item, (int) fits, null, handTo, done)).work(com.gaodynasty.gdynworld.api.script.Work.HAUL), d.priority()) == null) {
                done.run();
                return false;
            }
            return true;
        }
        if (!by.assign(hauler, job, d.priority(), com.gaodynasty.gdynworld.api.script.Work.HAUL)) {
            done.run();
            return false;
        }
        return true;
    }

    @Nullable
    private static GdynNpc nearest(List<GdynNpc> list, GdynNpc to) {
        GdynNpc best = null;
        for (GdynNpc n : list) {
            if (n.isAlive() && (best == null || n.distanceToSqr(to) < best.distanceToSqr(to))) {
                best = n;
            }
        }
        return best;
    }
}
