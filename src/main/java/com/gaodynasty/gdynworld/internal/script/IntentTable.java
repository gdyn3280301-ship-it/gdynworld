package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.ChunkCensus;
import com.gaodynasty.gdynworld.api.script.Intent;
import com.gaodynasty.gdynworld.api.script.IntentShapes;
import com.gaodynasty.gdynworld.api.script.IntentSpec;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Sides;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 预告的表（{@link com.gaodynasty.gdynworld.api.script.Intents} 的实现）。每个预告是各列数组里的一格，句柄是「代数 &lt;&lt; 32 | 槽位」，
 * 结束时代数加一、槽位放回，旧句柄自然失效——等于对象池，只是池里是数组的一格，不是对象。反应同样是一张表，按预告串成双向链表。
 * <p>
 * 时间：落地和反应挂在 256 格的时间轮上（每格一列 long：代数 | 槽位，最高位区分预告 / 反应），到点核对表里的时间和代数，
 * 改过时间的旧项自然作废。每刻末尾（{@link ServerTickEvent.Post}）先把这一刻改过的预告一起同步、通知，再处理到点的。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class IntentTable {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int WHEEL = 256;
    private static final long REACTION = 1L << 31;
    /** 通知 AI 时最多看这么多个区块（再大的范围只通知目标本人）。 */
    private static final int MAX_CHUNKS = 81;

    // ---- 预告（SoA） ----
    private static int cap = 64, size;
    private static ServerLevel[] level = new ServerLevel[cap];
    private static IntentSpec[] spec = new IntentSpec[cap];
    private static int[] gen = new int[cap];
    private static boolean[] live = new boolean[cap], dirty = new boolean[cap];
    private static double[] x = new double[cap], y = new double[cap], z = new double[cap];
    private static double[] dx = new double[cap], dy = new double[cap], dz = new double[cap];
    private static int[] anchor = new int[cap], target = new int[cap], caster = new int[cap];
    private static long[] start = new long[cap], impact = new long[cap];
    private static float[] params = new float[cap * 4];
    private static Object[] onImpact = new Object[cap], onWithdraw = new Object[cap];
    private static int[] reactHead = new int[cap];
    private static final IntArrayList FREE = new IntArrayList(), DIRTY = new IntArrayList();
    private static int liveCount;

    // ---- 反应（SoA） ----
    private static int rCap = 64, rSize;
    private static int[] rIntent = new int[rCap], rGen = new int[rCap], rEntity = new int[rCap], rLead = new int[rCap];
    private static int[] rPrev = new int[rCap], rNext = new int[rCap];
    private static long[] rAt = new long[rCap];
    private static String[] rKey = new String[rCap];
    private static Runnable[] rAction = new Runnable[rCap];
    private static boolean[] rLive = new boolean[rCap];
    private static final IntArrayList R_FREE = new IntArrayList();

    // ---- 时间轮 ----
    private static final LongArrayList[] BUCKETS = new LongArrayList[WHEEL];
    private static LongArrayList scratch = new LongArrayList();
    private static final IntArrayList FIRE_R = new IntArrayList(), FIRE_I = new IntArrayList();

    /** 正在处理到点的那一刻（这时再约到这一刻的往后挪一刻，不然这一格已经处理过了）。 */
    private static long processing = Long.MIN_VALUE;

    /** 每个玩家收到过的声明（索引 → 版本），换了版本才重发。 */
    private static final Map<UUID, Int2IntOpenHashMap> SENT = new HashMap<>();

    static {
        for (int i = 0; i < WHEEL; i++) {
            BUCKETS[i] = new LongArrayList();
        }
    }

    private IntentTable() {}

    // ---- 句柄 ----

    private static int slot(long h) {
        return (int) (h & 0x7FFFFFFFL);
    }

    private static int valid(long h) {
        int s = slot(h);
        return s < size && live[s] && gen[s] == (int) (h >>> 32) ? s : -1;
    }

    private static long handle(int s) {
        return ((long) gen[s] << 32) | s;
    }

    public static boolean alive(long h) {
        return valid(h) >= 0;
    }

    // ---- 新建 / 结束 ----

    public static long announce(IntentSpec sp, @Nullable Entity by, @Nullable ServerLevel lv, Vec3 at, Vec3 dir, int ticks) {
        if (lv == null) {
            throw new IllegalArgumentException("Intent needs a server level");
        }
        int s = FREE.isEmpty() ? grow() : FREE.popInt();
        long now = lv.getGameTime();
        level[s] = lv;
        spec[s] = sp;
        live[s] = true;
        x[s] = at.x;
        y[s] = at.y;
        z[s] = at.z;
        Vec3 d = dir.lengthSqr() > 1.0E-8 ? dir.normalize() : by != null ? by.getLookAngle() : new Vec3(0, 0, 1);
        dx[s] = d.x;
        dy[s] = d.y;
        dz[s] = d.z;
        anchor[s] = -1;
        target[s] = -1;
        caster[s] = by != null ? by.getId() : -1;
        start[s] = now;
        impact[s] = Math.max(now + Math.max(0, ticks), processing + 1);
        Arrays.fill(params, s * 4, s * 4 + 4, 0);
        onImpact[s] = null;
        onWithdraw[s] = null;
        reactHead[s] = -1;
        liveCount++;
        mark(s);
        schedule(impact[s], handle(s));
        return handle(s);
    }

    private static int grow() {
        if (size == cap) {
            cap *= 2;
            level = Arrays.copyOf(level, cap);
            spec = Arrays.copyOf(spec, cap);
            gen = Arrays.copyOf(gen, cap);
            live = Arrays.copyOf(live, cap);
            dirty = Arrays.copyOf(dirty, cap);
            x = Arrays.copyOf(x, cap);
            y = Arrays.copyOf(y, cap);
            z = Arrays.copyOf(z, cap);
            dx = Arrays.copyOf(dx, cap);
            dy = Arrays.copyOf(dy, cap);
            dz = Arrays.copyOf(dz, cap);
            anchor = Arrays.copyOf(anchor, cap);
            target = Arrays.copyOf(target, cap);
            caster = Arrays.copyOf(caster, cap);
            start = Arrays.copyOf(start, cap);
            impact = Arrays.copyOf(impact, cap);
            params = Arrays.copyOf(params, cap * 4);
            onImpact = Arrays.copyOf(onImpact, cap);
            onWithdraw = Arrays.copyOf(onWithdraw, cap);
            reactHead = Arrays.copyOf(reactHead, cap);
        }
        gen[size] = 1;
        return size++;
    }

    @SuppressWarnings("unchecked")
    public static void end(long h, Intent.End why) {
        int s = valid(h);
        if (s < 0) {
            return;
        }
        Object cb = why == Intent.End.IMPACT ? onImpact[s] : onWithdraw[s];
        if (cb != null) {
            try {
                ((Consumer<Intent>) cb).accept(new Intent(h));
            } catch (RuntimeException e) {
                LOGGER.error("Intent {} callback failed", spec[s].id(), e);
            }
        }
        if (valid(h) != s) {
            return;   // 回调里已经结束了
        }
        for (int r = reactHead[s]; r >= 0; ) {
            int next = rNext[r];
            freeReaction(r);
            r = next;
        }
        if (spec[s].visible() != IntentSpec.Visible.NONE) {
            PacketDistributor.sendToPlayersInDimension(level[s], new IntentNet.Hide(h, why == Intent.End.IMPACT));
        }
        live[s] = false;
        gen[s]++;
        level[s] = null;
        spec[s] = null;
        onImpact[s] = null;
        onWithdraw[s] = null;
        liveCount--;
        FREE.add(s);
    }

    // ---- 读 ----

    @Nullable
    public static IntentSpec spec(long h) {
        int s = valid(h);
        return s >= 0 ? spec[s] : null;
    }

    @Nullable
    public static ServerLevel level(long h) {
        int s = valid(h);
        return s >= 0 ? level[s] : null;
    }

    @Nullable
    public static Entity caster(long h) {
        int s = valid(h);
        return s >= 0 && caster[s] >= 0 ? level[s].getEntity(caster[s]) : null;
    }

    @Nullable
    public static LivingEntity target(long h) {
        int s = valid(h);
        return s >= 0 && target[s] >= 0 && level[s].getEntity(target[s]) instanceof LivingEntity e ? e : null;
    }

    private static Vec3 posOf(int s) {
        if (anchor[s] >= 0) {
            Entity e = level[s].getEntity(anchor[s]);
            if (e != null) {
                return e.position();
            }
        }
        return new Vec3(x[s], y[s], z[s]);
    }

    private static Vec3 dirOf(int s) {
        return new Vec3(dx[s], dy[s], dz[s]);
    }

    public static Vec3 pos(long h) {
        int s = valid(h);
        return s >= 0 ? posOf(s) : Vec3.ZERO;
    }

    public static Vec3 dir(long h) {
        int s = valid(h);
        return s >= 0 ? dirOf(s) : Vec3.ZERO;
    }

    public static Vec3 end(long h) {
        int s = valid(h);
        if (s < 0) {
            return Vec3.ZERO;
        }
        Vec3 p = posOf(s);
        return spec[s].shape() instanceof IntentShapes.Builtin b && b.kind().equals(IntentShapes.LINE) ? p.add(dirOf(s).scale(b.a())) : p;
    }

    public static long start(long h) {
        int s = valid(h);
        return s >= 0 ? start[s] : 0;
    }

    public static long impact(long h) {
        int s = valid(h);
        return s >= 0 ? impact[s] : 0;
    }

    public static int ticksLeft(long h) {
        int s = valid(h);
        return s >= 0 ? (int) Math.max(0, impact[s] - level[s].getGameTime()) : 0;
    }

    public static float progress(long h) {
        int s = valid(h);
        if (s < 0) {
            return 1;
        }
        long span = impact[s] - start[s];
        return span <= 0 ? 1 : Math.clamp((level[s].getGameTime() - start[s]) / (float) span, 0, 1);
    }

    public static float param(long h, int i) {
        int s = valid(h);
        return s >= 0 && i >= 0 && i < 4 ? params[s * 4 + i] : 0;
    }

    public static boolean covers(long h, Entity e) {
        int s = valid(h);
        return s >= 0 && coversSlot(s, e);
    }

    private static boolean coversSlot(int s, Entity e) {
        return e.getId() == target[s] || spec[s].shape().hits(posOf(s), dirOf(s), e.getBoundingBox());
    }

    public static List<LivingEntity> hits(long h, Predicate<LivingEntity> filter) {
        int s = valid(h);
        if (s < 0) {
            return List.of();
        }
        Vec3 p = posOf(s), d = dirOf(s);
        var shape = spec[s].shape();
        List<LivingEntity> out = new ArrayList<>(level[s].getEntitiesOfClass(LivingEntity.class, shape.bounds(p, d),
                e -> e.isAlive() && shape.hits(p, d, e.getBoundingBox()) && filter.test(e)));
        if (target[s] >= 0 && level[s].getEntity(target[s]) instanceof LivingEntity t && t.isAlive() && !out.contains(t) && filter.test(t)) {
            out.add(t);
        }
        return out;
    }

    public static List<Intent> covering(LivingEntity e) {
        List<Intent> out = new ArrayList<>();
        for (int s = 0; s < size; s++) {
            if (live[s] && level[s] == e.level() && coversSlot(s, e)) {
                out.add(new Intent(handle(s)));
            }
        }
        return out;
    }

    public static void forEach(ServerLevel lv, Consumer<Intent> action) {
        for (int s = 0; s < size; s++) {
            if (live[s] && level[s] == lv) {
                action.accept(new Intent(handle(s)));
            }
        }
    }

    // ---- 改 ----

    private static void mark(int s) {
        if (!dirty[s]) {
            dirty[s] = true;
            DIRTY.add(s);
        }
    }

    public static void move(long h, Vec3 at) {
        int s = valid(h);
        if (s >= 0) {
            anchor[s] = -1;
            x[s] = at.x;
            y[s] = at.y;
            z[s] = at.z;
            mark(s);
        }
    }

    public static void face(long h, Vec3 d) {
        int s = valid(h);
        if (s >= 0 && d.lengthSqr() > 1.0E-8) {
            Vec3 n = d.normalize();
            dx[s] = n.x;
            dy[s] = n.y;
            dz[s] = n.z;
            mark(s);
        }
    }

    public static void follow(long h, Entity e) {
        int s = valid(h);
        if (s >= 0) {
            anchor[s] = e.getId();
            mark(s);
        }
    }

    public static void target(long h, @Nullable LivingEntity e) {
        int s = valid(h);
        if (s >= 0) {
            target[s] = e != null ? e.getId() : -1;
            mark(s);
        }
    }

    public static void param(long h, int i, float v) {
        int s = valid(h);
        if (s >= 0 && i >= 0 && i < 4) {
            params[s * 4 + i] = v;
            mark(s);
        }
    }

    public static void onEnd(long h, Intent.End why, Consumer<Intent> action) {
        int s = valid(h);
        if (s >= 0) {
            if (why == Intent.End.IMPACT) {
                onImpact[s] = action;
            } else {
                onWithdraw[s] = action;
            }
        }
    }

    public static void retime(long h, int ticks) {
        int s = valid(h);
        if (s < 0) {
            return;
        }
        impact[s] = Math.max(level[s].getGameTime() + Math.max(0, ticks), processing + 1);
        schedule(impact[s], h);
        for (int r = reactHead[s]; r >= 0; r = rNext[r]) {
            rAt[r] = Math.max(level[s].getGameTime() + 1, impact[s] - rLead[r]);
            schedule(rAt[r], REACTION | ((long) rGen[r] << 32) | r);
        }
        mark(s);
    }

    // ---- 反应 ----

    public static boolean react(long h, String key, LivingEntity who, int lead, Runnable action) {
        int s = valid(h);
        if (s < 0) {
            return false;
        }
        int r = reactHead[s];
        while (r >= 0 && !(rEntity[r] == who.getId() && rKey[r].equals(key))) {
            r = rNext[r];
        }
        if (r < 0) {
            r = R_FREE.isEmpty() ? growReactions() : R_FREE.popInt();
            rLive[r] = true;
            rIntent[r] = s;
            rEntity[r] = who.getId();
            rKey[r] = key;
            rPrev[r] = -1;
            rNext[r] = reactHead[s];
            if (reactHead[s] >= 0) {
                rPrev[reactHead[s]] = r;
            }
            reactHead[s] = r;
        }
        rLead[r] = Math.max(0, lead);
        rAction[r] = action;
        rAt[r] = Math.max(level[s].getGameTime() + 1, impact[s] - rLead[r]);
        schedule(rAt[r], REACTION | ((long) rGen[r] << 32) | r);
        return true;
    }

    private static int growReactions() {
        if (rSize == rCap) {
            rCap *= 2;
            rIntent = Arrays.copyOf(rIntent, rCap);
            rGen = Arrays.copyOf(rGen, rCap);
            rEntity = Arrays.copyOf(rEntity, rCap);
            rLead = Arrays.copyOf(rLead, rCap);
            rPrev = Arrays.copyOf(rPrev, rCap);
            rNext = Arrays.copyOf(rNext, rCap);
            rAt = Arrays.copyOf(rAt, rCap);
            rKey = Arrays.copyOf(rKey, rCap);
            rAction = Arrays.copyOf(rAction, rCap);
            rLive = Arrays.copyOf(rLive, rCap);
        }
        return rSize++;
    }

    private static void freeReaction(int r) {
        int s = rIntent[r];
        if (rPrev[r] >= 0) {
            rNext[rPrev[r]] = rNext[r];
        } else {
            reactHead[s] = rNext[r];
        }
        if (rNext[r] >= 0) {
            rPrev[rNext[r]] = rPrev[r];
        }
        rLive[r] = false;
        rGen[r]++;
        rAction[r] = null;
        rKey[r] = null;
        R_FREE.add(r);
    }

    // ---- 时间轮 ----

    private static void schedule(long at, long entry) {
        BUCKETS[(int) (at & (WHEEL - 1))].add(entry);
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (liveCount == 0) {
            return;
        }
        flush();
        long now = event.getServer().overworld().getGameTime();
        processing = now;
        try {
            fire(now);
        } finally {
            processing = Long.MIN_VALUE;
        }
    }

    private static void fire(long now) {
        LongArrayList bucket = BUCKETS[(int) (now & (WHEEL - 1))];
        if (bucket.isEmpty()) {
            return;
        }
        BUCKETS[(int) (now & (WHEEL - 1))] = scratch;   // 换一列空的，回调里新约的进新列
        scratch = bucket;
        LongArrayList keep = BUCKETS[(int) (now & (WHEEL - 1))];
        for (int k = 0; k < bucket.size(); k++) {
            long e = bucket.getLong(k);
            int s = (int) (e & 0x7FFFFFFFL), g = (int) (e >>> 32);
            if ((e & REACTION) != 0) {
                if (s < rSize && rLive[s] && rGen[s] == g) {
                    if (rAt[s] == now) {
                        FIRE_R.add(s);
                    } else if (rAt[s] > now) {
                        keep.add(e);   // 一圈以后的
                    }
                }
            } else if (s < size && live[s] && gen[s] == g) {
                if (impact[s] == now) {
                    FIRE_I.add(s);
                } else if (impact[s] > now) {
                    keep.add(e);
                }
            }
        }
        scratch.clear();
        for (int k = 0; k < FIRE_R.size(); k++) {   // 反应先于落地
            int r = FIRE_R.getInt(k);
            if (!rLive[r] || rAt[r] != now) {
                continue;
            }
            int s = rIntent[r];
            Runnable action = rAction[r];
            Entity who = level[s].getEntity(rEntity[r]);
            freeReaction(r);
            if (who != null && who.isAlive()) {
                try {
                    action.run();
                } catch (RuntimeException ex) {
                    LOGGER.error("Intent reaction failed", ex);
                }
            }
        }
        FIRE_R.clear();
        for (int k = 0; k < FIRE_I.size(); k++) {
            int s = FIRE_I.getInt(k);
            if (live[s] && impact[s] == now) {
                end(handle(s), Intent.End.IMPACT);
            }
        }
        FIRE_I.clear();
    }

    // ---- 同步和通知（每刻末尾，这一刻改过的一起） ----

    private static void flush() {
        for (int k = 0; k < DIRTY.size(); k++) {
            int s = DIRTY.getInt(k);
            dirty[s] = false;
            if (!live[s]) {
                continue;
            }
            long h = handle(s);
            send(s, h);
            if (spec[s].aiSees() && ScriptType.anyThreat) {
                notifyThreat(s, h);
            }
        }
        DIRTY.clear();
    }

    private static void send(int s, long h) {
        IntentSpec sp = spec[s];
        if (sp.visible() == IntentSpec.Visible.NONE) {
            return;
        }
        Vec3 p = posOf(s);
        Entity by = caster[s] >= 0 ? level[s].getEntity(caster[s]) : null;
        IntentNet.Show show = null;
        double range = Shaders.RANGE * Shaders.RANGE;
        for (ServerPlayer pl : level[s].players()) {
            if (pl.distanceToSqr(p) > range || !visible(s, h, sp, pl, by)) {
                continue;
            }
            Int2IntOpenHashMap sent = SENT.computeIfAbsent(pl.getUUID(), u -> {
                Int2IntOpenHashMap m = new Int2IntOpenHashMap();
                m.defaultReturnValue(-1);
                return m;
            });
            if (sent.get(sp.index()) != sp.version()) {
                sent.put(sp.index(), sp.version());
                PacketDistributor.sendToPlayer(pl, IntentNet.Spec.of(sp));
            }
            if (show == null) {
                show = new IntentNet.Show(h, sp.index(), p.x, p.y, p.z, (float) dx[s], (float) dy[s], (float) dz[s], anchor[s], target[s],
                        caster[s], start[s], impact[s], Arrays.copyOfRange(params, s * 4, s * 4 + 4));
            }
            PacketDistributor.sendToPlayer(pl, show);
        }
    }

    private static boolean visible(int s, long h, IntentSpec sp, ServerPlayer pl, @Nullable Entity by) {
        boolean ok = switch (sp.visible()) {
            case ALL -> true;
            case CASTER_SIDE -> by == null || by == pl || Sides.relation(by, pl).friendly();
            case TARGETED -> coversSlot(s, pl);
            case NONE -> false;
        };
        return ok && (sp.visibleIf() == null || sp.visibleIf().test(new Intent(h), pl));
    }

    private static void notifyThreat(int s, long h) {
        Vec3 p = posOf(s), d = dirOf(s);
        var shape = spec[s].shape();
        AABB box = shape.bounds(p, d);
        int x0 = (int) Math.floor(box.minX) >> 4, x1 = (int) Math.floor(box.maxX) >> 4;
        int z0 = (int) Math.floor(box.minZ) >> 4, z1 = (int) Math.floor(box.maxZ) >> 4;
        Intent intent = new Intent(h);
        Entity tgt = target[s] >= 0 ? level[s].getEntity(target[s]) : null;
        if ((long) (x1 - x0 + 1) * (z1 - z0 + 1) <= MAX_CHUNKS) {
            for (int cx = x0; cx <= x1; cx++) {
                for (int cz = z0; cz <= z1; cz++) {
                    List<LivingEntity> in = ChunkCensus.in(level[s], ChunkPos.asLong(cx, cz));
                    for (int i = 0; i < in.size(); i++) {
                        LivingEntity e = in.get(i);
                        if (e.getId() != caster[s] && e != tgt && e.isAlive() && shape.hits(p, d, e.getBoundingBox())) {
                            ScriptRuntime.threat(e, intent);
                            if (valid(h) < 0) {
                                return;   // 有人在回调里撤了它
                            }
                        }
                    }
                }
            }
        }
        if (tgt instanceof LivingEntity t && t.isAlive() && t.getId() != caster[s]) {
            ScriptRuntime.threat(t, intent);
        }
    }

    // ---- 清理 ----

    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SENT.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        for (int s = 0; s < size; s++) {
            if (live[s]) {
                live[s] = false;
                gen[s]++;
                level[s] = null;
                spec[s] = null;
                onImpact[s] = null;
                onWithdraw[s] = null;
                FREE.add(s);
            }
        }
        liveCount = 0;
        for (int r = 0; r < rSize; r++) {
            if (rLive[r]) {
                rLive[r] = false;
                rGen[r]++;
                rAction[r] = null;
                R_FREE.add(r);
            }
        }
        for (LongArrayList b : BUCKETS) {
            b.clear();
        }
        DIRTY.clear();
        Arrays.fill(dirty, false);
        SENT.clear();
    }
}
