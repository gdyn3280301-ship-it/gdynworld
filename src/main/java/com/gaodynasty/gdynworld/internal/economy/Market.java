package com.gaodynasty.gdynworld.internal.economy;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Needs;
import com.gaodynasty.gdynworld.api.script.Offers;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.BuildingStorage;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.BuildOrder;
import com.gaodynasty.gdynworld.internal.npc.task.BuildTask;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 需求 / 供给调度。每 2 秒：
 * <ol>
 *   <li>收集需求（建筑脚本的、坏了要修的、工地缺的料、NPC 脚本的、行为树里正在跑的需求节点）和供给
 *       （建筑脚本的、肯给的建筑仓储里的物品、闲着的人能出的劳动）；</li>
 *   <li>按急的先，给每个需求找同一方的、最近的、还有余量的供给，选一个两边都接受的渠道；</li>
 *   <li>远程的当场转过去；要人跑的就把人加进共享任务（{@link Jobs}）：同一个收货方 + 同一种资源是一个搬运任务。
 *       <b>没有预约</b>：已经在处理多少由任务里每个人分到的量合计出来；供给方的余量 = 现有 - 已经分出去的。</li>
 *   <li>派人直接走自主决策（{@link com.gaodynasty.gdynworld.api.script.Autonomy}）：比手上的事急才去，听令的不去，玩家命令不被打断。</li>
 * </ol>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Market {
    private static final int INTERVAL = 40;
    /** 搬运 / 上门找供给方的最远距离。 */
    private static final double RANGE = 128.0;
    /** 一座坏了的建筑最多同时派几个建筑工。 */
    private static final int REPAIR_CREW = 2;
    /** 上门失败后的退避（刻），每失败一次翻倍。 */
    private static final int VISIT_BACKOFF = 200;

    /** 工地上等料的建造者的取料信箱（他们在做施工命令，不走自主决策，由施工任务自己来取）。 */
    private static final Map<UUID, NpcTask> SITE_FETCH = new HashMap<>();
    /** 上门失败的退避：NPC → (到哪一刻之前不配, 连续失败次数)。 */
    private static final Map<UUID, long[]> BACKOFF = new HashMap<>();

    private Market() {}

    /**
     * 这个 NPC 能不能接一个优先级为 {@code priority} 的活：不在听令、手上没有玩家命令；比手上自主在做的急
     * （{@link com.gaodynasty.gdynworld.api.script.Autonomy#beats}）；它的脚本不拒绝这种活（{@code NpcScript.acceptsJob}）。
     */
    static boolean available(GdynNpc n, int priority, Res res, Channel channel) {
        return n.freeToReact() && !SITE_FETCH.containsKey(n.getUUID())
                && com.gaodynasty.gdynworld.api.script.Autonomy.beats(priority, n.taskPriority())
                && ScriptRuntime.acceptsJob(n, res, channel);
    }

    /** 工地上等料的建造者在自己的施工任务里领取料活（是施工的一部分）。 */
    @Nullable
    public static NpcTask takeForSite(GdynNpc npc) {
        return SITE_FETCH.remove(npc.getUUID());
    }

    /** 上门失败（VisitTask 调）。 */
    static void visitFailed(GdynNpc npc) {
        long[] b = BACKOFF.computeIfAbsent(npc.getUUID(), k -> new long[2]);
        b[1] = Math.min(b[1] + 1, 6);
        b[0] = npc.level().getGameTime() + (VISIT_BACKOFF << (b[1] - 1));
    }

    private static boolean backingOff(GdynNpc npc, long now) {
        long[] b = BACKOFF.get(npc.getUUID());
        return b != null && now < b[0];
    }

    /** 供给方已经分出去多少（所有搬运 / 上门任务里从它那拿的份）。 */
    private static long committed(ServerLevel level, UUID supplier, Res res) {
        long n = 0;
        for (var t : com.gaodynasty.gdynworld.internal.npc.task.TaskManager.get(level).all()) {
            if (t instanceof Jobs.Planned p && p.res.equals(res)) {
                n += p.from(supplier);
            }
        }
        return n;
    }

    /** 这个需求已经在路上多少。 */
    private static long incoming(ServerLevel level, Demand d) {
        var t = com.gaodynasty.gdynworld.internal.npc.task.TaskManager.get(level)
                .find("lordera:haul", List.of(d.key, d.need.res));
        return t instanceof Jobs.Planned p ? p.inFlight() : 0;
    }

    // ---- 收集 ----

    /** 一个供给：哪座建筑、哪一方、给什么、多少、怎么给。 */
    private record Supply(@Nullable BuildingInstance building, @Nullable GdynNpc npc, String side, Offers.Offer offer, Vec3 pos) {
        /** 供给方的 id（预约按它记）。 */
        UUID id() {
            return building != null ? building.id() : npc.getUUID();
        }
    }

    /** 一个需求：谁要（建筑 / 工地 / NPC）、哪一方、要什么、在哪，以及能帮它跑腿的人。 */
    private record Demand(String key, String side, Needs.Need need, Vec3 pos, @Nullable BuildingInstance building,
                          @Nullable GdynNpc npc, List<GdynNpc> helpers) {}

    @SubscribeEvent
    static void onTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getGameTime() % INTERVAL != 11 || com.gaodynasty.gdynworld.internal.npc.NpcClock.paused()) {
            return;
        }
        level.getProfiler().push("lordera:dispatch");   // 服务端性能采样：调度
        try {
            dispatch(level);
        } finally {
            level.getProfiler().pop();
        }
    }

    private static void dispatch(ServerLevel level) {
        long now = level.getGameTime();
        Factions factions = Factions.get(level.getServer());

        List<Supply> supplies = new ArrayList<>();
        List<Demand> demands = new ArrayList<>();
        // 每座建筑正在跑的修建工地（一次算好，后面不用每座建筑都把所有工地扫一遍）。
        Map<UUID, BuildOrder> sitesByBuilding = new HashMap<>();
        for (var site : WorkSites.get(level).all()) {
            if (site instanceof BuildOrder o && o.building() != null && !o.isFinished()) {
                sitesByBuilding.put(o.building(), o);
            }
        }
        for (BuildingInstance b : BuildingManager.get(level).all()) {
            String side = b.ownerKey(factions);
            side = side != null ? side : "";
            Vec3 pos = Vec3.atCenterOf(b.bounds().getCenter());
            // 坏了（建好过、现在缺方块 / 方块不对）：需要施工。要有人来修（建筑工），不会自己修好。
            if (b.activated() && !b.demolishing() && b.completeness() < 0.9999F) {
                BuildOrder running = sitesByBuilding.get(b.id());
                int workers = running != null ? running.workerIds().size() : 0;
                int wanted = REPAIR_CREW - workers;
                if (wanted > 0) {
                    Needs.Need n = new Needs().need(Res.CONSTRUCTION, wanted).urgency(com.gaodynasty.gdynworld.api.script.Urgency.NORMAL).via(Channel.WORK);
                    demands.add(new Demand("b:" + b.id(), side, n, pos, b, null, List.of()));
                }
            }
            if (!b.functional() || b.demolishing()) {
                continue;
            }
            Offers offers = new Offers();
            if (ScriptRuntime.shareStorage(level, b)) {
                // 仓储里的物品：按种类合起来，都可以被搬走。
                Map<Item, Long> counts = new LinkedHashMap<>();
                var inv = BuildingStorage.of(level, b);
                for (int i = 0; i < inv.getSlots(); i++) {
                    ItemStack s = inv.getStackInSlot(i);
                    if (!s.isEmpty()) {
                        counts.merge(s.getItem(), (long) s.getCount(), Long::sum);
                    }
                }
                counts.forEach((item, n) -> offers.offer(Res.item(item), n));
            }
            ScriptRuntime.buildingOffers(level, b, offers);
            for (Offers.Offer o : offers.list()) {
                supplies.add(new Supply(b, null, side, o, pos));
            }
            Needs needs = new Needs();
            ScriptRuntime.buildingNeeds(level, b, needs);
            for (Needs.Need n : needs.list()) {
                demands.add(new Demand("b:" + b.id(), side, n, pos, b, null, List.of()));
            }
        }
        // 工地：还缺的料（减掉建造者背包里已经有的），建造者自己去拿。
        for (var site : WorkSites.get(level).all()) {
            if (!(site instanceof BuildOrder order) || order.isFinished()) {
                continue;
            }
            List<GdynNpc> waiting = new ArrayList<>();
            for (int id : order.workerIds()) {
                if (level.getEntity(id) instanceof GdynNpc w && w.currentTask() instanceof BuildTask bt && bt.waitingForMaterial()) {
                    waiting.add(w);
                }
            }
            if (waiting.isEmpty()) {
                continue; // 没人在等料：先不派
            }
            BuildingInstance home = order.building() != null ? BuildingManager.get(level).get(order.building()) : null;
            String side = home != null && home.ownerKey(factions) != null ? home.ownerKey(factions) : waiting.get(0).ownerKey();
            Vec3 pos = waiting.get(0).position();
            for (var e : order.materials()) {
                long missing = e.need() - e.have();
                if (missing > 0) {
                    Needs.Need n = new Needs().need(Res.item(e.item()), missing).urgency(com.gaodynasty.gdynworld.api.script.Urgency.HIGH).via(Channel.HAUL);
                    demands.add(new Demand("s:" + order.id(), side, n, pos, null, null, waiting));
                }
            }
        }
        // 行为树里正在跑的需求节点：缺口 = 声明的量 - 实际库存。
        for (SupplyDemandBoard.Decl decl : SupplyDemandBoard.snapshot(level)) {
            if (decl.dir() != SupplyDemandBoard.Dir.NEED) {
                continue;
            }
            long gap = decl.amount() - Stock.amount(level, decl.owner(), decl.res());
            if (gap > 0) {
                String side = decl.owner().ownerKey(factions);
                Needs.Need n = new Needs().need(decl.res(), gap).urgency(decl.urgency()).via(decl.channels().toArray(new Channel[0]));
                demands.add(new Demand("b:" + decl.owner().id(), side != null ? side : "", n, Vec3.atCenterOf(decl.owner().bounds().getCenter()),
                        decl.owner(), null, List.of()));
            }
        }
        // NPC 脚本的需求（饿了要吃饭这类由战斗附属的脚本声明）。
        for (GdynNpc npc : level.getEntities(com.gaodynasty.gdynworld.internal.registry.GdynEntities.NPC.get(), e -> e.isAlive())) {
            Needs needs = new Needs();
            ScriptRuntime.npcNeeds(npc, needs);
            for (Needs.Need n : needs.list()) {
                demands.add(new Demand("n:" + npc.getUUID(), npc.ownerKey(), n, npc.position(), null, npc, List.of(npc)));
            }
            // 闲着的 NPC 能提供的劳动（比如建筑工的施工）。
            if (npc.freeToReact() && !SITE_FETCH.containsKey(npc.getUUID())) { // 真能不能接看需求多急（match 里）
                Offers offers = new Offers();
                ScriptRuntime.npcOffers(npc, offers);
                for (Offers.Offer o : offers.list()) {
                    supplies.add(new Supply(null, npc, npc.ownerKey(), o, npc.position()));
                }
            }
        }
        if (demands.isEmpty() || supplies.isEmpty()) {
            return;
        }
        // 按资源建索引：每个需求只看同一种资源的供给（不是「需求数 × 所有供给」）。
        Map<Res, List<Supply>> byRes = new HashMap<>();
        for (Supply s : supplies) {
            byRes.computeIfAbsent(s.offer.res, r -> new ArrayList<>()).add(s);
        }
        demands.sort(Comparator.comparingInt((Demand d) -> -d.need.priority()));
        for (Demand d : demands) {
            List<Supply> candidates = byRes.get(d.need.res);
            if (candidates != null) {
                match(level, d, candidates, now);
            }
        }
    }


    // ---- 撮合 ----

    private static void match(ServerLevel level, Demand d, List<Supply> supplies, long now) {
        Res res = d.need.res;
        long want = d.need.amount - incoming(level, d);
        if (want <= 0) {
            return;
        }
        Supply best = null;
        double bestDist = RANGE * RANGE;
        for (Supply s : supplies) {
            if (d.building != null && s.building == d.building) {
                continue;
            }
            if (s.npc != null && !available(s.npc, d.need.priority(), res, Channel.WORK)) {
                continue; // 这个人在做更急的
            }
            if (!s.offer.forAnyone() && (d.side.isEmpty() || !d.side.equals(s.side))) {
                continue; // 只给自己这一方
            }
            if (s.offer.amount - committed(level, s.id(), res) <= 0 || channel(d, s) == null) {
                continue;
            }
            double dist = s.pos.distanceToSqr(d.pos);
            if (dist < bestDist) {
                best = s;
                bestDist = dist;
            }
        }
        if (best == null) {
            return;
        }
        long amount = Math.min(want, best.offer.amount - committed(level, best.id(), res));
        Channel ch = channel(d, best);
        var tasks = com.gaodynasty.gdynworld.internal.npc.task.TaskManager.get(level);
        switch (ch) {
            case WORK -> {
                // 上工：派这个人去需求方干活。现在只有一种活：修建筑（把缺的方块做成工地，料照常走工地的需求）。
                if (!Res.CONSTRUCTION.equals(res) || d.building == null) {
                    return;
                }
                BuildOrder order = com.gaodynasty.gdynworld.internal.building.BuildingPlacement.repairOrder(level, d.building);
                if (order != null) {
                    tasks.pend(order, best.npc);   // 工地是共享任务：按 ID 加入
                    if (!best.npc.runAutonomous(new com.gaodynasty.gdynworld.internal.npc.task.JoinTask(order.id, null), d.need.priority())) {
                        tasks.unpend(order, best.npc);
                    }
                }
            }
            case REMOTE -> {
                // 远程：两边都是建筑库存，当场转过去（要守恒：先确认拿得出、放得进）。
                long can = Math.min(Stock.extract(level, best.building, res, amount, true), Stock.insert(level, d.building, res, amount, true));
                if (can > 0) {
                    long got = Stock.extract(level, best.building, res, can, false);
                    Stock.insert(level, d.building, res, got, false);
                }
            }
            case VISIT -> {
                GdynNpc npc = d.npc;
                if (npc == null || !available(npc, d.need.priority(), res, Channel.VISIT) || best.offer.service() == null
                        || backingOff(npc, now)) {
                    return;
                }
                Jobs.Planned job = Jobs.visit(tasks, best.building, res, best.offer.service());
                job.plan(npc, new Jobs.Share(best.id(), best.building, amount));
                tasks.pend(job, npc);
                if (!npc.runAutonomous(new com.gaodynasty.gdynworld.internal.npc.task.JoinTask(job.id, null), d.need.priority())) {
                    job.shares.remove(npc.getUUID());
                    tasks.unpend(job, npc);
                }
            }
            case HAUL -> {
                Item item = res.asItem();
                GdynNpc hauler = pickHauler(level, d);
                if (item == null || hauler == null) {
                    return;
                }
                long fits = Stock.insertItems(hauler.backpack(), item, Math.min(amount, Integer.MAX_VALUE), true);
                if (fits <= 0) {
                    return;
                }
                UUID to = d.building != null ? d.building.id() : null; // 工地 / NPC 自己用：拿到背包里就行
                Jobs.Planned job = Jobs.haul(tasks, d.key, res, item, to);
                Jobs.Share share = new Jobs.Share(best.id(), best.building, fits);
                job.plan(hauler, share);
                if (d.helpers.contains(hauler)) {
                    // 等料的建造者：放进取料信箱，施工任务自己来取；拿完从搬运任务里清掉他那份
                    SITE_FETCH.put(hauler.getUUID(), new HaulTask(level, best.building, item, (int) fits, null, null,
                            () -> job.shares.remove(hauler.getUUID())));
                    return;
                }
                // 工地的料：不是等料的建造者自己去拿，就送到他手上。
                // 送到哪：建筑的进建筑；NPC 自己要的交到他手上（本人来取就是放自己背包）；工地的料交给最近的建造者
                GdynNpc handTo = d.building != null ? null : d.npc != null ? (d.npc != hauler ? d.npc : null) : nearest(d.helpers, hauler);
                if (handTo != null) {
                    if (!hauler.runAutonomous(new HaulTask(level, best.building, item, (int) fits, null, handTo,
                            () -> job.shares.remove(hauler.getUUID())), d.need.priority())) {
                        job.shares.remove(hauler.getUUID());
                    }
                    return;
                }
                tasks.pend(job, hauler);
                if (!hauler.runAutonomous(new com.gaodynasty.gdynworld.internal.npc.task.JoinTask(job.id, null), d.need.priority())) {
                    job.shares.remove(hauler.getUUID());
                    tasks.unpend(job, hauler);
                }
            }
        }
    }

    /** 两边都接受的渠道：建筑之间能远程就远程；NPC 要服务就上门；物品就搬运。 */
    @Nullable
    private static Channel channel(Demand d, Supply s) {
        var a = d.need.channels();
        var b = s.offer.channels();
        if (d.building != null && a.contains(Channel.REMOTE) && b.contains(Channel.REMOTE) && s.offer.res.isStock()) {
            return Channel.REMOTE;
        }
        if (s.npc != null) {
            return d.building != null && a.contains(Channel.WORK) && b.contains(Channel.WORK) ? Channel.WORK : null;
        }
        if (d.npc != null && a.contains(Channel.VISIT) && b.contains(Channel.VISIT)) {
            return Channel.VISIT;
        }
        if (a.contains(Channel.HAUL) && b.contains(Channel.HAUL) && s.offer.res.kind() == Res.Kind.ITEM) {
            return Channel.HAUL;
        }
        return null;
    }

    /**
     * 谁去搬：没有「搬运工」这种身份，谁看到了需求和供给、闲着（或者手上的调度活没这个急），谁就能搬。
     * 先找需求自己带的帮手（工地上等料的建造者自己去拿），再找附近同一方的 NPC（送到建造者手上）。越急找得越远。
     */
    @Nullable
    private static GdynNpc pickHauler(ServerLevel level, Demand d) {
        int p = d.need.priority();
        for (GdynNpc h : d.helpers) {
            if (available(h, p, d.need.res, Channel.HAUL) || (!SITE_FETCH.containsKey(h.getUUID()) && h.currentTask() instanceof BuildTask)) {
                return h; // 等料的建造者手上是施工（不是自主的），但等料时可以自己去拿
            }
        }
        GdynNpc best = null;
        double range = d.need.urgency() == com.gaodynasty.gdynworld.api.script.Urgency.CRITICAL ? 128 : 64;
        double bestDist = range * range;
        for (GdynNpc n : level.getEntities(com.gaodynasty.gdynworld.internal.registry.GdynEntities.NPC.get(),
                e -> e.isAlive() && d.side.equals(e.ownerKey()) && !d.helpers.contains(e))) {
            double dist = n.position().distanceToSqr(d.pos);
            if (dist < bestDist && available(n, p, d.need.res, Channel.HAUL)) {
                best = n;
                bestDist = dist;
            }
        }
        return best;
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

    /** 调试 / 文档用：物品 id。 */
    static String name(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }
}
