package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * NPC 之间的推挤，每个维度每刻批量算一次（同步屏障：主线程拍快照 → 计算线程并行算每个 NPC 受的推力 → 主线程统一加上，全在这一刻里做完）。
 * <p>
 * 原版每个生物每刻各自按碰撞箱查一次附近实体（{@code getEntities} + 过滤器），一对 NPC 被处理两遍。这里参照服务端优化模组的做法：
 * <ul>
 *   <li>NPC 自己的网格（按 X/Z 分格、链表分桶），只查周围 3×3 格，不走原版实体查询和过滤器；</li>
 *   <li>只拍需要的数字（位置、碰撞箱、能不能被推），计算线程上没有对象分配、互不写同一处；</li>
 *   <li>推力公式和原版 {@code Entity.push(Entity)} 一样，一对实体双方各推一遍的效果也保留（手感不变）；</li>
 *   <li>挤压伤害（{@code maxEntityCramming}）按同一次计数判断，不另外再查。</li>
 * </ul>
 * 只管 NPC 和 NPC 之间；NPC 和玩家、原版生物、船之间仍由对方的原版推挤处理（对方会把双方一起推开）。
 * 不进批处理、照原版自己推的 NPC：挂了推挤相关脚本钩子的、在记分板队伍里的、骑乘中、刚性的（{@code canBeCollidedWith}）、无碰撞的。
 * 离玩家远、挤成一团的按 {@link NpcVanillaHooks#pushDue()} 降频（那一刻不受力）。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class NpcPush {
    private static final Map<ServerLevel, List<GdynNpc>> LEVELS = PerLevel.map();
    private static final double PUSH = 0.05;

    private NpcPush() {}

    static void add(ServerLevel level, GdynNpc npc) {
        if (npc.pushSlot >= 0) {
            return;
        }
        List<GdynNpc> list = LEVELS.computeIfAbsent(level, l -> new ArrayList<>());
        npc.pushSlot = list.size();
        list.add(npc);
    }

    static void remove(ServerLevel level, GdynNpc npc) {
        List<GdynNpc> list = LEVELS.get(level);
        int i = npc.pushSlot;
        npc.pushSlot = -1;
        if (list == null || i < 0 || i >= list.size() || list.get(i) != npc) {
            return;
        }
        GdynNpc last = list.remove(list.size() - 1);
        if (last != npc) {
            list.set(i, last);
            last.pushSlot = i;
        }
    }

    /** 这一刻花在批量推挤上的时间（纳秒）和参与的 NPC 数，给 {@code /lordera workers} 看。 */
    private static volatile long lastNanos;
    private static volatile int lastCount;

    public static long lastNanos() {
        return lastNanos;
    }

    public static int lastCount() {
        return lastCount;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            List<GdynNpc> list = LEVELS.get(level);
            if (list != null && list.size() >= 2) {
                long t = System.nanoTime();
                run(level, list);
                lastNanos = System.nanoTime() - t;
            }
        }
    }

    private static void run(ServerLevel level, List<GdynNpc> all) {
        // 1. 主线程拍快照（只拍进批处理的）
        int cap = all.size();
        GdynNpc[] npcs = new GdynNpc[cap];
        int n = 0;
        double cell = 1.0;
        for (GdynNpc npc : all) {
            if (!npc.isRemoved() && npc.batchPush()) {
                npcs[n++] = npc;
                cell = Math.max(cell, npc.getBbWidth());
            }
        }
        lastCount = n;
        if (n < 2) {
            return;
        }
        double[] x = new double[n], z = new double[n], box = new double[n * 6];
        boolean[] pushable = new boolean[n], due = new boolean[n];
        long[] key = new long[n];
        int[] next = new int[n];
        Long2IntOpenHashMap head = new Long2IntOpenHashMap(n);
        head.defaultReturnValue(-1);
        double inv = 1.0 / cell;
        for (int i = 0; i < n; i++) {
            GdynNpc npc = npcs[i];
            x[i] = npc.getX();
            z[i] = npc.getZ();
            AABB b = npc.getBoundingBox();
            int o = i * 6;
            box[o] = b.minX; box[o + 1] = b.minY; box[o + 2] = b.minZ;
            box[o + 3] = b.maxX; box[o + 4] = b.maxY; box[o + 5] = b.maxZ;
            pushable[i] = npc.isPushable();
            due[i] = pushable[i] && npc.pushDue();
            long k = cellKey((int) Math.floor(x[i] * inv), (int) Math.floor(z[i] * inv));
            key[i] = k;
            next[i] = head.put(k, i);   // 链表分桶：新的插在头上
        }

        // 2. 计算线程：每个 NPC 只写自己那一格结果
        double[] dx = new double[n], dz = new double[n];
        int[] crowd = new int[n];
        Workers.parallelFor(n, i -> {
            if (!due[i]) {
                return;
            }
            int cx = (int) Math.floor(x[i] * inv), cz = (int) Math.floor(z[i] * inv);
            int o = i * 6;
            double ax = 0, az = 0;
            int count = 0;
            for (int gx = cx - 1; gx <= cx + 1; gx++) {
                for (int gz = cz - 1; gz <= cz + 1; gz++) {
                    for (int j = head.get(cellKey(gx, gz)); j >= 0; j = next[j]) {
                        if (j == i) {
                            continue;
                        }
                        int p = j * 6;
                        if (box[o] >= box[p + 3] || box[o + 3] <= box[p] || box[o + 1] >= box[p + 4] || box[o + 4] <= box[p + 1]
                                || box[o + 2] >= box[p + 5] || box[o + 5] <= box[p + 2]) {
                            continue;   // 碰撞箱不相交（和原版 AABB.intersects 一样是开区间）
                        }
                        count++;
                        // 原版 Entity.push(Entity)：对方在哪个方向，就往反方向推自己
                        double d0 = x[j] - x[i], d1 = z[j] - z[i];
                        double d2 = Math.max(Math.abs(d0), Math.abs(d1));
                        if (d2 < 0.01) {
                            continue;
                        }
                        d2 = Math.sqrt(d2);
                        double s = Math.min(1.0, 1.0 / d2) / d2 * PUSH;
                        // 原版里双方各推一遍：自己推对方（对方要能被推）一次，对方推自己一次
                        int times = pushable[j] ? 2 : 1;
                        ax -= d0 * s * times;
                        az -= d1 * s * times;
                    }
                }
            }
            dx[i] = ax;
            dz[i] = az;
            crowd[i] = count;
        });

        // 3. 主线程统一加上
        int cramming = level.getGameRules().getInt(GameRules.RULE_MAX_ENTITY_CRAMMING);
        for (int i = 0; i < n; i++) {
            if (!due[i]) {
                continue;
            }
            GdynNpc npc = npcs[i];
            npc.pushedCount(crowd[i]);
            if (npc.isRemoved()) {
                continue;
            }
            if (dx[i] != 0 || dz[i] != 0) {
                npc.push(dx[i], 0.0, dz[i]);
            }
            if (cramming > 0 && crowd[i] > cramming - 1 && npc.getRandom().nextInt(4) == 0) {
                npc.hurt(npc.damageSources().cramming(), 6.0F);
            }
        }
    }

    private static long cellKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }
}
