package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.api.script.Autonomy;
import com.gaodynasty.gdynworld.api.script.Reactions;
import com.gaodynasty.gdynworld.api.script.Targeting;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * 「等敌人」：闲着的 NPC 不轮询，而是登记在自己射程覆盖的区块上，有事才找一次。叫醒它的事：
 * <ul>
 *   <li>有活体进了这些区块（进世界、跨区块，{@code ChunkCensus} 的事件）、或这些区块里有 NPC 换了阵营色；</li>
 *   <li>它自己刚闲下来、换了区块、射程变了；阵营关系改了（{@code Factions.version}）、寻敌策略换了；</li>
 *   <li>脚本 {@link Targeting#wake} / {@link Targeting#wakeAround}（自定义条件自己会变时用，比如烟雾散了）；</li>
 *   <li>上一次范围里有候选但看不见（被墙挡着，墙可能被拆、人可能走出来）：一秒后再看；策略的 {@code recheck} 要求定时看的按它的间隔。</li>
 * </ul>
 * 附近一个候选都没有的闲着的 NPC 完全不花时间。同一个 NPC 两次搜索至少隔 5 刻（一群人同时进来只找一次）。
 */
@net.neoforged.fml.common.EventBusSubscriber(modid = com.gaodynasty.gdynworld.GdynWorld.MOD_ID)
public final class TargetWatch {
    private TargetWatch() {}

    private record Handler(String id, int priority, BiFunction<GdynNpc, LivingEntity, Node> react) {}

    private static volatile List<Handler> handlers = List.of();
    private static volatile int top;
    private static volatile int generation;

    /** 范围外多看一圈（这一圈里有候选时一秒后再看，防止有人在区块里面慢慢走进射程却没跨区块）。 */
    public static final double BAND = 24;
    private static final int MIN_GAP = 5, RECHECK = 20;

    /** 每个 NPC 身上的状态。 */
    public static final class Watch {
        boolean registered, searching;
        private Group group;
        private long observed;
        long request;
        long reserved=Long.MIN_VALUE;
        long center;
        int radius;
        long wakeAt = Long.MAX_VALUE, lastSearch = Long.MIN_VALUE / 2;
        int gen = -1, factions = Integer.MIN_VALUE;
        ServerLevel level;
    }

    private static final Map<ServerLevel,Budget> budgets=PerLevel.map();
    private static final class Budget {
        int tick, used;
        final com.gaodynasty.gdynworld.api.script.ReactiveQueue<GdynNpc> pending =
                new com.gaodynasty.gdynworld.api.script.ReactiveQueue<>();
        boolean allow(ServerLevel level,GdynNpc npc) {
            int now=level.getServer().getTickCount();
            int limit=com.gaodynasty.gdynworld.internal.config.GdynServerConfig.targetSearchBudget();
            if(tick!=now) {
                tick=now;
                used=0;
                // Reserve first, but only run a search in the NPC's own tick after eligibility checks.
                if(limit==0) pending.clear();
                else if (pending.size() != 0)
                    used = pending.drain(limit, queued -> queued.targetWatch().reserved = now);
            }
            Watch watch=npc.targetWatch();
            if(watch.reserved==now) { watch.reserved=Long.MIN_VALUE; return true; }
            if(limit>0 && used>=limit) {
                pending.offer(npc);
                return false;
            }
            pending.remove(npc);
            used++;
            return true;
        }
    }

    // A group subscribes to the chunk square once. Members retain independent deadlines,
    // async request tokens and budget positions. Entering a chunk only marks them awake.
    private static final class Group {
        final long center;
        final int radius;
        long signal;
        int size;

        Group(long center, int radius) {
            this.center = center;
            this.radius = radius;
        }

        void enter(Watch self) {
            // Do not wake the entrant for its own event. Do not consume an earlier
            // notification from someone else if it has not ticked since then.
            long before = signal++;
            if (self != null && self.group == this && self.observed == before) self.observed = signal;
        }
    }

    private static final Map<ServerLevel, Long2ObjectOpenHashMap<List<Group>>> WATCHERS = PerLevel.map();

    // ---- 登记反应 ----

    public static synchronized void add(String id, int priority, BiFunction<GdynNpc, LivingEntity, Node> react) {
        List<Handler> next = new ArrayList<>(handlers);
        next.removeIf(h -> h.id.equals(id));
        next.add(new Handler(id, priority, react));
        next.sort(Comparator.comparingInt(Handler::priority).reversed());
        handlers = List.copyOf(next);
        top = next.isEmpty() ? 0 : next.get(0).priority;
        generation++;
    }

    public static synchronized void remove(String id) {
        List<Handler> next = new ArrayList<>(handlers);
        next.removeIf(h -> h.id.equals(id));
        handlers = List.copyOf(next);
        top = next.isEmpty() ? 0 : next.get(0).priority;
        generation++;
    }

    /** 所有在等的 NPC 都重新找一次（寻敌策略换了）。 */
    public static void wakeAll() {
        generation++;
    }

    // ---- 每刻 ----

    /** 服务端每刻（{@code GdynNpc} 调）：该不该等、登记的区块对不对、到点了没有。没变化时只是几个字段比较。 */
    public static void tick(GdynNpc npc, ServerLevel level) {
        Watch w = npc.targetWatch();
        int t = top;
        // Park only truly idle watchers. Policy timers, pending rays, changing orders,
        // range audits and chunk/diplomacy notifications always take the full path.
        if (w.registered && w.wakeAt == Long.MAX_VALUE && !w.searching && t > 0
                && w.observed == w.group.signal && w.gen == generation && w.level == level
                && w.factions == com.gaodynasty.gdynworld.internal.faction.Factions.version()
                && w.center == ChunkPos.asLong(npc.getBlockX() >> 4, npc.getBlockZ() >> 4)
                && npc.tickCount % 20 != 0 && !npc.exec().hasWork() && npc.isAlive() && !npc.obeying()
                && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization()) return;
        if (t <= 0 || !npc.isAlive() || !npc.freeToReact() || !Autonomy.beats(t, npc.taskPriority())) {
            unregister(npc);
            return;
        }
        long now = level.getGameTime();
        long chunk = ChunkPos.asLong(npc.getBlockX() >> 4, npc.getBlockZ() >> 4);
        if (!w.registered || w.center != chunk || w.level != level || (npc.tickCount % 20 == 0 && radiusOf(npc) != w.radius)) {
            unregister(npc);
            register(npc, level, chunk, radiusOf(npc));
            w.wakeAt = Math.min(w.wakeAt, now);
        }
        if (w.observed != w.group.signal) {
            w.observed = w.group.signal;
            wake(w, now);
        }
        int fv = com.gaodynasty.gdynworld.internal.faction.Factions.version();
        if (w.gen != generation || w.factions != fv) {
            w.gen = generation;
            w.factions = fv;
            w.wakeAt = Math.min(w.wakeAt, now);
        }
        if (w.searching && now - w.lastSearch > 100) {
            w.searching = false;   // 回调没回来（后台出错）：别卡住，重新找
            w.wakeAt = Math.min(w.wakeAt, now);
        }
        if (now >= w.wakeAt && !w.searching) {
            if(!budgets.computeIfAbsent(level,k->new Budget()).allow(level,npc)) return;
            w.wakeAt = Long.MAX_VALUE;
            w.lastSearch = now;
            search(npc, level, w);
        }
    }

    private static int radiusOf(GdynNpc npc) {
        return (int) Math.ceil((Math.max(0, Targeting.policy().range(npc)) + BAND) / 16.0);
    }

    private static void search(GdynNpc npc, ServerLevel level, Watch w) {
        w.searching = true;
        long request=++w.request;
        Targeting.Policy policy = Targeting.policy();
        Targeting.search(npc, policy, (enemy, pending) -> {
            if(w.request!=request || w.level!=level || npc.level()!=level || !w.registered) return;
            w.searching = false;
            if(!npc.isAlive() || !npc.freeToReact()) return;
            if(w.gen!=generation || policy!=Targeting.policy()) { wake(npc); return; }
            long now = level.getGameTime();
            if (enemy != null) {
                for (Handler h : handlers) {
                    Node task = h.react.apply(npc, enemy);
                    if (task != null && Reactions.react(npc, h.priority, com.gaodynasty.gdynworld.api.script.Work.COMBAT, task)) {
                        return;   // 去打了（之后不闲着，下一刻自己撤掉登记）
                    }
                }
            }
            if (enemy != null || pending) {
                w.wakeAt = Math.min(w.wakeAt, now + RECHECK);
            }
            int again = policy.recheck(npc);
            if (again > 0) {
                w.wakeAt = Math.min(w.wakeAt, now + again);
            }
        });
    }

    // ---- 叫醒 ----

    public static void wake(GdynNpc npc) {
        Watch w = npc.targetWatch();
        if (w.registered && w.level != null) {
            wake(w, w.level.getGameTime());
        }
    }

    private static void wake(Watch w, long now) {
        w.wakeAt = Math.min(w.wakeAt, Math.max(now, w.lastSearch + MIN_GAP));
    }

    /** 玩家切游戏模式（如创造切生存）：下一刻模式已更新，叫醒射程覆盖当前区块的 NPC 重新扫描。 */
    @net.neoforged.bus.api.SubscribeEvent
    static void onGameModeChange(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangeGameModeEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp
                && !event.getNewGameMode().isCreative() && event.getNewGameMode() != net.minecraft.world.level.GameType.SPECTATOR) {
            sp.server.execute(() -> {
                if (sp.isAlive() && !sp.isRemoved()) {
                    entered(sp.serverLevel(), sp, ChunkPos.asLong(sp.getBlockX() >> 4, sp.getBlockZ() >> 4));
                }
            });
        }
    }

    /** 有活体进了这个区块（或在这里换了阵营）：叫醒射程覆盖这里的。 */
    public static void entered(ServerLevel level, LivingEntity who, long chunk) {
        var map = WATCHERS.get(level);
        List<Group> groups = map == null ? null : map.get(chunk);
        if (groups == null) return;
        Watch self = who instanceof GdynNpc npc ? npc.targetWatch() : null;
        for (int i = 0; i < groups.size(); i++) groups.get(i).enter(self);
    }

    public static void wakeAround(ServerLevel level, Vec3 pos, double radius) {
        int x0 = (int) Math.floor((pos.x - radius) / 16), x1 = (int) Math.floor((pos.x + radius) / 16);
        int z0 = (int) Math.floor((pos.z - radius) / 16), z1 = (int) Math.floor((pos.z + radius) / 16);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                entered(level, null, ChunkPos.asLong(x, z));
            }
        }
    }

    // ---- 登记 ----

    private static void register(GdynNpc npc, ServerLevel level, long chunk, int r) {
        Watch w = npc.targetWatch();
        var map = WATCHERS.computeIfAbsent(level, l -> new Long2ObjectOpenHashMap<>());
        // The center itself is always covered. Reuse that index instead of maintaining
        // a second map. Neighbouring centers may cover this chunk too.
        List<Group> here = map.get(chunk);
        Group group = null;
        if (here != null) {
            for (int i = 0; i < here.size(); i++) {
                Group candidate = here.get(i);
                if (candidate.center == chunk && candidate.radius == r) {
                    group = candidate;
                    break;
                }
            }
        }
        if (group == null) {
            group = new Group(chunk, r);
            int cx = ChunkPos.getX(chunk), cz = ChunkPos.getZ(chunk);
            for (int x = cx - r; x <= cx + r; x++) {
                for (int z = cz - r; z <= cz + r; z++) {
                    map.computeIfAbsent(ChunkPos.asLong(x, z), k -> new ArrayList<>(2)).add(group);
                }
            }
        }
        group.size++;
        w.group = group;
        w.observed = group.signal;
        w.registered = true;
        w.center = chunk;
        w.radius = r;
        w.level = level;
    }

    public static void unregister(GdynNpc npc) {
        Watch w = npc.targetWatch();
        if (!w.registered) {
            return;
        }
        w.registered = false;
        w.wakeAt = Long.MAX_VALUE;
        var budget=budgets.get(w.level);
        if(budget!=null) budget.pending.remove(npc);
        w.searching=false;
        w.request++;
        w.reserved=Long.MIN_VALUE;
        Group group = w.group;
        w.group = null;
        group.size--;
        ServerLevel level = w.level;
        w.level = null;
        if (group.size != 0) return;
        var map = WATCHERS.get(level);
        if (map == null) return;
        int cx = ChunkPos.getX(w.center), cz = ChunkPos.getZ(w.center);
        for (int x = cx - w.radius; x <= cx + w.radius; x++) {
            for (int z = cz - w.radius; z <= cz + w.radius; z++) {
                long k = ChunkPos.asLong(x, z);
                List<Group> list = map.get(k);
                if (list != null) {
                    list.remove(group);
                    if (list.isEmpty()) {
                        map.remove(k);
                    }
                }
            }
        }
    }

    /** 调试：这个维度登记着多少（区块, NPC）对。 */
    public static int registrations(ServerLevel level) {
        var map = WATCHERS.get(level);
        int n = 0;
        if (map != null) {
            for (List<Group> groups : map.values()) {
                for (Group group : groups) n += group.size;
            }
        }
        return n;
    }
}
