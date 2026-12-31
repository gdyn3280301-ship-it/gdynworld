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
        npc.pushSeen = Long.MIN_VALUE;
        npc.pushBox = null;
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

    private static final Map<ServerLevel, Frame> FRAMES = PerLevel.map();

    /** Reused only between completed worker barriers. The reference array is cleared even on failure. */
    private static final class Frame {
        GdynNpc[] units = new GdynNpc[0];
        double[] x,z,minX,maxX,minY,maxY,minZ,maxZ,dx,dz;
        int[] cellX,cellZ,next,first,crowd;
        byte[] edges;
        boolean[] custom,pushable,due,sleeping;
        int[] dense = new int[0];
        int originX, originZ, stride;
        Long2IntOpenHashMap sparse;
        boolean busy;

        void reserve(int size) {
            if (units.length >= size) return;
            int n = Math.max(size, units.length + (units.length >> 1));
            units = new GdynNpc[n];
            x = new double[n]; z = new double[n]; dx = new double[n]; dz = new double[n];
            minX = new double[n]; maxX = new double[n]; minY = new double[n]; maxY = new double[n];
            minZ = new double[n]; maxZ = new double[n];
            edges = new byte[n];
            cellX = new int[n]; cellZ = new int[n]; next = new int[n]; first = new int[n]; crowd = new int[n];
            custom = new boolean[n]; pushable = new boolean[n]; due = new boolean[n]; sleeping = new boolean[n];
        }

        boolean intersects(int i, int j) {
            return minX[i] < maxX[j] && maxX[i] > minX[j] && minZ[i] < maxZ[j] && maxZ[i] > minZ[j]
                    && minY[i] < maxY[j] && maxY[i] > minY[j];
        }

        void build(int n, int left, int right, int near, int far, boolean reactive) {
            // One cell of padding removes all nine edge checks. Z is the inner loop.
            long width = (long)right-left+3, depth = (long)far-near+3;
            long budget = Math.min(1L << 20, Math.max(1024L, 32L*n));
            if (reactive && width <= budget && depth <= budget / width) {
                int length = (int)(width*depth);
                if (dense.length < length) dense = new int[Math.min(1<<20, length + (length>>2))];
                java.util.Arrays.fill(dense, 0, length, -1);
                stride = (int)depth;
                originX = left-1; originZ = near-1;
                for (int i=0; i<n; i++) {
                    int slot = (cellX[i]-originX)*stride + cellZ[i]-originZ;
                    next[i] = dense[slot];
                    dense[slot] = i;
                }
            } else {
                stride = 0;
                if (sparse == null) {
                    sparse = new Long2IntOpenHashMap(n);
                    sparse.defaultReturnValue(-1);
                } else sparse.clear();
                for (int i=0; i<n; i++) next[i] = sparse.put(cellKey(cellX[i],cellZ[i]), i);
            }
        }

        int head(int gx,int gz) {
            return stride == 0 ? sparse.get(cellKey(gx,gz)) : dense[(gx-originX)*stride + gz-originZ];
        }
    }

    private static void run(ServerLevel level, List<GdynNpc> all) {
        Frame frame = FRAMES.computeIfAbsent(level, ignored -> new Frame());
        if (frame.busy) frame = new Frame();
        frame.reserve(all.size());
        frame.busy = true;
        try { run(level, all, frame); }
        finally {
            java.util.Arrays.fill(frame.units, null);
            frame.busy = false;
        }
    }

    private static void run(ServerLevel level, List<GdynNpc> all, Frame f) {
        GdynNpc[] npcs = f.units;
        int n = 0;
        double cell = 1.0;
        for (GdynNpc npc : all) {
            if (!npc.isRemoved() && npc.batchPush()) {
                npcs[n++] = npc;
                cell = Math.max(cell, npc.getBbWidth());
            }
        }
        lastCount = n;
        if (n < 2) return;
        double[] x = f.x, z = f.z;
        boolean[] pushable = f.pushable, due = f.due, custom = f.custom;
        int[] first = f.first, next = f.next;
        int left = Integer.MAX_VALUE, right = Integer.MIN_VALUE, near = Integer.MAX_VALUE, far = Integer.MIN_VALUE;
        double inv = 1.0 / cell;
        boolean reactive = com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization();
        long tick = level.getGameTime();
        // Isolated unchanged boxes need another scan only if a new or moving neighbour could overlap.
        boolean[] sleeping = f.sleeping;
        int changed = 0;
        int sleepers = 0;
        double extent = 0;
        for (int i = 0; i < n; i++) {
            GdynNpc npc = npcs[i];
            x[i] = npc.getX();
            z[i] = npc.getZ();
            AABB b = npc.getBoundingBox();
            // Bound actual box offsets too (models may use asymmetric collision boxes).
            extent = Math.max(extent, Math.max(Math.max(x[i]-b.minX, b.maxX-x[i]),
                    Math.max(z[i]-b.minZ, b.maxZ-z[i])));
            f.minX[i] = b.minX; f.minY[i] = b.minY; f.minZ[i] = b.minZ;
            f.maxX[i] = b.maxX; f.maxY[i] = b.maxY; f.maxZ[i] = b.maxZ;
            int gx = f.cellX[i] = (int)Math.floor(x[i]*inv);
            int gz = f.cellZ[i] = (int)Math.floor(z[i]*inv);
            left = Math.min(left,gx); right = Math.max(right,gx);
            near = Math.min(near,gz); far = Math.max(far,gz);
            first[i] = 0;
            due[i] = sleeping[i] = false;
            custom[i] = npc.customPushQuery();
            if (custom[i]) pushable[i] = npc.isPushable();
            if (reactive) {
                if (npc.pushSeen != tick - 1 || !b.equals(npc.pushBox)) {
                    changed++;
                    first[i] = -1;
                    npc.pushIsolated = false;
                } else if (npc.pushIsolated && !custom[i]) {
                    sleeping[i] = true;
                    sleepers++;
                }
                npc.pushSeen = tick;
                npc.pushBox = b;
            }
        }

        if (reactive && sleepers == n) {
            for (int i=0; i<n; i++) if (npcs[i].pushDue()) npcs[i].pushedCount(0);
            return;
        }
        f.build(n, left, right, near, far, reactive);
        // For dense motion the normal parallel pass is cheaper than maintaining a second grid.
        boolean sparse = reactive && sleepers > 0 && changed * 8 < n;
        var wake = sparse && changed > 0 ? new it.unimi.dsi.fastutil.longs.LongOpenHashSet(changed * 9) : null;
        if (wake != null) {
            for (int i=0; i<n; i++) if (first[i] == -1) {
                int cx = f.cellX[i], cz = f.cellZ[i];
                for (int gx=cx-1; gx<=cx+1; gx++) for (int gz=cz-1; gz<=cz+1; gz++) wake.add(cellKey(gx,gz));
            }
        }
        // With ordinary 0.6-wide mobs in 1-block cells many outer rows are
        // unreachable. Use an outward epsilon at exact/negative cell boundaries.
        final double pad = extent + 1e-6, cellSize = cell;
        // 2. 计算线程：每个 NPC 只写自己那一格结果
        // Include off-cadence neighbours: their pushability still affects the other body's impulse.
        Workers.parallelFor(n, i -> {
            int cx = f.cellX[i], cz = f.cellZ[i];
            first[i] = 0;
            if (sparse && sleeping[i] && (wake == null || !wake.contains(cellKey(cx,cz)))) return;
            int edges = 15;
            if (reactive && pad < cellSize) {
                edges = (f.minX[i] - pad <= cx * cellSize ? 1 : 0)
                      | (f.maxX[i] + pad >= (cx + 1) * cellSize ? 2 : 0)
                      | (f.minZ[i] - pad <= cz * cellSize ? 4 : 0)
                      | (f.maxZ[i] + pad >= (cz + 1) * cellSize ? 8 : 0);
            }
            f.edges[i] = (byte)edges;
            for (int gx = cx - (edges & 1); gx <= cx + ((edges >> 1) & 1); gx++) {
                for (int gz = cz - ((edges >> 2) & 1); gz <= cz + (edges >> 3); gz++) {
                    for (int j = f.head(gx, gz); j >= 0; j = next[j]) {
                        if (i != j && f.intersects(i, j)) {
                            first[i] = j + 1;
                            return;
                        }
                    }
                }
            }
        });
        boolean any = false;
        for (int i = 0; i < n; i++) {
            GdynNpc npc = npcs[i];
            if (reactive) npc.pushIsolated = first[i] == 0;
            if (first[i] == 0) {
                if ((!custom[i] || pushable[i]) && npc.pushDue()) npc.pushedCount(0);
                continue;
            }
            if (!custom[i]) pushable[i] = npc.isPushable();
            due[i] = pushable[i] && npc.pushDue();
            any |= due[i];
        }
        if (!any) return;
        double[] dx = f.dx, dz = f.dz;
        int[] crowd = f.crowd;
        Workers.parallelFor(n, i -> {
            if (!due[i]) {
                return;
            }
            int cx = f.cellX[i], cz = f.cellZ[i];
            double ax = 0, az = 0;
            int count = 0;
            // Resume the original traversal at the first contact; do not rescan empty buckets.
            int hit = first[i] - 1;
            int startX = f.cellX[hit], startZ = f.cellZ[hit];
            int edges = f.edges[i];
            for (int gx = startX; gx <= cx + ((edges >> 1) & 1); gx++) {
                for (int gz = gx == startX ? startZ : cz - ((edges >> 2) & 1); gz <= cz + (edges >> 3); gz++) {
                    int begin = gx == startX && gz == startZ ? hit : f.head(gx, gz);
                    for (int j = begin; j >= 0; j = next[j]) {
                        if (j == i) {
                            continue;
                        }
                        if (j != hit && !f.intersects(i, j)) {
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
