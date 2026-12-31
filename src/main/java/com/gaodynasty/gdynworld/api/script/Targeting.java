package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.TargetWatch;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 寻敌策略：NPC 自己找敌人时（空闲主动寻敌、攻击移动、自动攻击还追不追）按它来。核心只给机制（空间查询、距离、视线、任务），
 * 「谁算候选、谁优先、旧目标什么时候放弃」由脚本定：规则脚本登记一个策略，优先级高的生效，摘掉脚本就撤掉。
 * <pre>{@code
 * Targeting.use("mymod:smoke", 10, new Targeting.Policy() {
 *     @Override public boolean candidate(GdynNpc npc, LivingEntity e) {
 *         return Targeting.DEFAULT.candidate(npc, e) && !Smoke.inside(e);   // 进烟的不能成为新目标
 *     }
 *     // keep 不改：已经锁定的照默认规则继续追
 * });
 * LivingEntity enemy = Targeting.find(npc);       // 按现在生效的策略找一个（当场查视线）
 * Targeting.findAsync(npc, e -> { ... });          // 视线放到后台线程查，下一刻在主线程回调
 * }</pre>
 * 空闲主动寻敌本身是内置规则脚本 {@code core:BasicCombat} 登记的 {@link #onSighted}（通知式，不轮询），关掉它 NPC 就不会自己去找敌人，
 * 手动下令攻击照常能用。攻击移动扫描敌人的频率由攻击移动任务自己控制，只问策略「找谁」「还追不追」。
 */
public final class Targeting {
    private Targeting() {}

    /** 一个寻敌策略。每个方法都有默认实现，只改想改的。 */
    public interface Policy {
        /** 多远以内找（默认原版 {@code FOLLOW_RANGE}）。 */
        default double range(GdynNpc npc) {
            return npc.getAttributeValue(Attributes.FOLLOW_RANGE);
        }

        /** 能不能成为新目标（默认：敌对，看得见）。视线最贵，只对排在前面的候选查。 */
        default boolean candidate(GdynNpc npc, LivingEntity e) {
            // 只打敌对阵营（NPC、玩家、原版和模组生物一样判断，见 Sides）；创造/旁观玩家不主动打
            return Fight.isEnemy(npc, e)
                    && !(e instanceof net.minecraft.world.entity.player.Player p && (p.isCreative() || p.isSpectator()));
        }

        /** 被打了还不还手（默认：不是自己人、不是盟友就还手，原版怪物打过来也还手）。 */
        default boolean retaliate(GdynNpc npc, LivingEntity attacker) {
            var r = com.gaodynasty.gdynworld.api.script.Sides.relation(npc, attacker);
            return attacker.isAlive() && r != Relation.SELF && r != Relation.ALLY
                    && !(attacker instanceof net.minecraft.world.entity.player.Player p && (p.isCreative() || p.isSpectator()));
        }

        /** 视线条件（默认要看得见；走原版 {@code Sensing}，同一刻同一对只算一次）。单独拆开，只对排在最前面的几个候选查。 */
        default boolean visible(GdynNpc npc, LivingEntity e) {
            return npc.getSensing().hasLineOfSight(e);
        }

        /** 优先顺序：小的先（默认按距离平方，最近的先）。 */
        default double score(GdynNpc npc, LivingEntity e) {
            return e.distanceToSqr(npc);
        }

        /** 已经锁定的目标还追不追（默认：活着、非创造/旁观、仍为敌对且在两倍范围内）。 */
        default boolean keep(GdynNpc npc, LivingEntity current) {
            double keep = range(npc) * 2;
            var rel = Sides.relation(npc, current);
            if (rel == Relation.SELF || rel == Relation.ALLY) {
                return false;
            }
            if (!Fight.isEnemy(npc, current) && npc.getLastHurtByMob() != current) {
                return false;
            }
            return current.isAlive() && !current.isRemoved()
                    && !(current instanceof net.minecraft.world.entity.player.Player p && (p.isCreative() || p.isSpectator()))
                    && current.distanceToSqr(npc) <= keep * keep;
        }

        /**
         * 闲着等敌人时，没有通知也要隔多久再找一次（刻；默认 0 = 只在有事时找）。候选条件会自己变、又不方便在变的时候
         * 调 {@link Targeting#wake} 的策略（比如按时间、按天气）返回一个间隔。
         */
        default int recheck(GdynNpc npc) {
            return 0;
        }
    }

    /** 默认策略：范围内最近的、看得见的敌人；锁定的在两倍范围内一直追。 */
    public static final Policy DEFAULT = new Policy() {};

    private record Entry(String id, int priority, Policy policy) {}

    private static final List<Entry> POLICIES = new ArrayList<>();

    /** 登记一个策略（同 ID 替换）；优先级最高的生效。在等敌人的 NPC 都会按新策略重新找一次。 */
    public static synchronized void use(String id, int priority, Policy policy) {
        POLICIES.removeIf(e -> e.id.equals(id));
        POLICIES.add(new Entry(id, priority, policy));
        POLICIES.sort(Comparator.comparingInt(Entry::priority).reversed());
        TargetWatch.wakeAll();
    }

    /** 撤掉一个策略。 */
    public static synchronized void remove(String id) {
        POLICIES.removeIf(e -> e.id.equals(id));
        TargetWatch.wakeAll();
    }

    /** 现在生效的策略（没人登记就是默认的）。 */
    public static synchronized Policy policy() {
        return POLICIES.isEmpty() ? DEFAULT : POLICIES.get(0).policy;
    }

    // ---- 等敌人（通知式） ----

    /**
     * 闲着的 NPC 看到敌人时做什么（同 ID 替换；优先级和 {@link Autonomy} 同一把尺子，只有比手上的事急、不在听令、没有玩家命令时才问）。
     * 不轮询：NPC 登记在射程覆盖的区块上，有活体进来、阵营变了、策略换了、它自己闲下来或换了区块时才找一次（见 {@link #wake}）。
     * 返回 null 表示这次不管（一秒后再看一次）。
     */
    public static void onSighted(String id, int priority, java.util.function.BiFunction<GdynNpc, LivingEntity, com.gaodynasty.gdynworld.internal.npc.ai.Node> react) {
        TargetWatch.add(id, priority, react);
    }

    public static void removeSighted(String id) {
        TargetWatch.remove(id);
    }

    /** 锁定目标变了：{@code to} 是 null 表示放弃了。 */
    public record TargetChanged(Mob mob, @Nullable LivingEntity from, @Nullable LivingEntity to) {}

    /**
     * 任何生物（NPC、原版和模组的 Mob）锁定的目标变了。不轮询，挂在原版 {@code setTarget} 的事件和 NPC 的实际锁定上。
     * 比如「谁盯上玩家了」：{@code Targeting.TARGET_CHANGED.filter(c -> c.to() instanceof ServerPlayer).on(...)}；
     * 要跟着挂载走写 {@code own(...)}。
     */
    public static final Signal<TargetChanged> TARGET_CHANGED = new Signal<>("lordera:target_changed");

    /** 叫这个 NPC 重新找一次（脚本的候选条件变了时用，比如它身边的烟散了）。没在等敌人的不用管。 */
    public static void wake(GdynNpc npc) {
        TargetWatch.wake(npc);
    }

    /** 叫射程覆盖这一片的等敌人的 NPC 都重新找一次（比如一团烟散了：{@code wakeAround(level, 烟的位置, 烟的半径)}）。 */
    public static void wakeAround(net.minecraft.server.level.ServerLevel level, net.minecraft.world.phys.Vec3 pos, double radius) {
        TargetWatch.wakeAround(level, pos, radius);
    }

    // ---- 找 ----

    /** 按现在生效的策略找一个新目标（当场查视线；没有就是 null）。 */
    @Nullable
    public static LivingEntity find(GdynNpc npc) {
        return find(npc, policy());
    }

    /**
     * 按这个策略找：区块普查里范围内的实体 → 候选资格 → 按 score 排 → 从前往后查视线，第一个看得见的就是。
     * 默认按距离排时由近到远一圈圈找，近处找到看得见的就不再往外扩。
     */
    @Nullable
    public static LivingEntity find(GdynNpc npc, Policy policy) {
        double range = policy.range(npc);
        if (range <= 0 || !(npc.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return null;
        }
        if (defaultScore(policy)) {
            Rings rings = new Rings(level, npc, policy, range);
            List<LivingEntity> ready = new ArrayList<>();
            while (rings.next(ready)) {
                for (LivingEntity e : ready) {
                    if (policy.visible(npc, e)) {
                        return e;
                    }
                }
                ready.clear();
            }
            return null;
        }
        List<LivingEntity> found = ChunkCensus.around(level, npc.position(), range, e -> e != npc && policy.candidate(npc, e));
        found.sort(Comparator.comparingDouble(e -> policy.score(npc, e)));
        for (LivingEntity e : found) {
            if (policy.visible(npc, e)) {
                return e;
            }
        }
        return null;
    }

    /** 后台查视线时最多查前几个候选。 */
    private static final int ASYNC_CANDIDATES = 8;
    private static final ClassValue<Boolean> DEFAULT_VISIBLE = defaults("visible");
    private static final ClassValue<Boolean> DEFAULT_SCORE = defaults("score");

    /** 按现在生效的策略找，视线在后台线程查（见 {@link #findAsync(GdynNpc, Policy, java.util.function.Consumer)}）。 */
    public static void findAsync(GdynNpc npc, java.util.function.Consumer<LivingEntity> done) {
        findAsync(npc, policy(), done);
    }

    /**
     * 和 {@link #find} 一样找，但最贵的一步（视线射线）放到后台：主线程按策略选出排在最前面的 {@value #ASYNC_CANDIDATES} 个候选
     * （默认按距离时由近到远一圈圈找，够了就停），后台（或 GPU 批处理）按顺序查谁看得见，下一刻在主线程回调
     * （找到的那个按策略再复核一次，没有就是 null；NPC 没了不回调）。策略重写了 {@code visible} 时当场按 {@link #find} 找、马上回调。
     */
    public static void findAsync(GdynNpc npc, Policy policy, java.util.function.Consumer<LivingEntity> done) {
        search(npc, policy, (e, pending) -> done.accept(e));
    }

    /**
     * 内核用：同 {@link #findAsync}，回调多一个 {@code pending}——没找到，但附近有候选只是这次不成立（看不见、刚好在射程外一点），
     * 等敌人的 NPC 据此决定要不要过一会儿再看。
     */
    public static void search(GdynNpc npc, Policy policy, java.util.function.BiConsumer<LivingEntity, Boolean> done) {
        if (!(npc.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            done.accept(null, false);
            return;
        }
        if (!defaultVisible(policy)) {
            LivingEntity e = find(npc, policy);
            done.accept(e, e == null && anyNear(level, npc, policy));
            return;
        }
        double range = policy.range(npc);
        if (range <= 0) {
            done.accept(null, false);
            return;
        }
        List<LivingEntity> found;
        boolean band;
        if (defaultScore(policy)) {
            Rings rings = new Rings(level, npc, policy, range);
            found = new ArrayList<>();
            while (found.size() < ASYNC_CANDIDATES && rings.next(found)) {
                // 一圈圈往外，凑够前几个就停
            }
            band = rings.band;
        } else {
            found = ChunkCensus.around(level, npc.position(), range, e -> e != npc && policy.candidate(npc, e));
            found.sort(Comparator.comparingDouble(e -> policy.score(npc, e)));
            band = false;
        }
        net.minecraft.world.phys.Vec3 from = npc.getEyePosition();
        List<LivingEntity> picked = new ArrayList<>(ASYNC_CANDIDATES);
        List<net.minecraft.world.phys.Vec3> eyes = new ArrayList<>(ASYNC_CANDIDATES);
        double minX = from.x, minY = from.y, minZ = from.z, maxX = from.x, maxY = from.y, maxZ = from.z;
        for (LivingEntity e : found) {
            if (picked.size() >= ASYNC_CANDIDATES) {
                break;
            }
            net.minecraft.world.phys.Vec3 to = e.getEyePosition();
            if (to.distanceToSqr(from) > 128 * 128) {
                continue;   // 原版视线：超过 128 格当看不见
            }
            picked.add(e);
            eyes.add(to);
            minX = Math.min(minX, to.x); minY = Math.min(minY, to.y); minZ = Math.min(minZ, to.z);
            maxX = Math.max(maxX, to.x); maxY = Math.max(maxY, to.y); maxZ = Math.max(maxZ, to.z);
        }
        boolean nearMiss = band || !found.isEmpty();
        if (picked.isEmpty()) {
            done.accept(null, nearMiss);
            return;
        }
        var bounds = new net.minecraft.world.level.levelgen.structure.BoundingBox(
                (int) Math.floor(minX) - 1, (int) Math.floor(minY) - 1, (int) Math.floor(minZ) - 1,
                (int) Math.floor(maxX) + 1, (int) Math.floor(maxY) + 1, (int) Math.floor(maxZ) + 1);
        BlockSnapshot snap = com.gaodynasty.gdynworld.internal.config.GdynServerConfig.sharedSenses()
                ? com.gaodynasty.gdynworld.internal.npc.ai.path.SectionSnapshots.sight(level, bounds)
                : Async.snapshot(level, bounds);
        java.util.function.IntConsumer back = i -> {
            // Both GPU and CPU snapshots lack moving blocks. Recheck the live ray
            // only where a structure can interfere. Later candidates have not
            // passed the snapshot test, so they always need a full sight check.
            if (i >= 0 && npc.level() == level && npc.isAlive()) {
                var eye = npc.getEyePosition();
                for (int n = i; n < picked.size(); n++) {
                    LivingEntity e = picked.get(n);
                    if (e.level() != level || !e.isAlive() || e.isRemoved() || !policy.candidate(npc, e)) continue;
                    if ((n != i || !eye.equals(from) || !eyes.get(n).equals(e.getEyePosition())
                            || com.gaodynasty.gdynworld.internal.physics.movement.Platforms.mayBlockSight(
                            level, eye, e.getEyePosition())) && !policy.visible(npc, e)) continue;
                    done.accept(e, false);
                    return;
                }
            }
            done.accept(null, true);
        };
        // Both backends batch at tick end. Policy and live moving-structure checks stay here.
        com.gaodynasty.gdynworld.internal.gpu.GpuSight.request(level, npc, from, eyes, snap, back);
    }

    /** 自定义视线的策略没找到时：射程（加一圈）里有没有候选（有就过一会儿再看）。 */
    private static boolean anyNear(net.minecraft.server.level.ServerLevel level, GdynNpc npc, Policy policy) {
        double r = policy.range(npc) + TargetWatch.BAND;
        return !ChunkCensus.around(level, npc.position(), r, e -> e != npc && policy.candidate(npc, e)).isEmpty();
    }

    /**
     * 由近到远按区块环（切比雪夫距离）取候选。每处理完一环，距离已经确定比下一环所有实体都近的候选按距离排好交出去；
     * 射程外一圈（{@link TargetWatch#BAND}）里的候选只记一个标记，不交出去。
     */
    private static final class Rings {
        final net.minecraft.server.level.ServerLevel level;
        final GdynNpc npc;
        final Policy policy;
        final double range2, band2;
        final int cx, cz, last;
        final double px, py, pz;
        int ring;
        boolean band;
        final List<LivingEntity> held = new ArrayList<>();

        Rings(net.minecraft.server.level.ServerLevel level, GdynNpc npc, Policy policy, double range) {
            this.level = level;
            this.npc = npc;
            this.policy = policy;
            this.range2 = range * range;
            double b = range + TargetWatch.BAND;
            this.band2 = b * b;
            this.px = npc.getX();
            this.py = npc.getY();
            this.pz = npc.getZ();
            this.cx = npc.getBlockX() >> 4;
            this.cz = npc.getBlockZ() >> 4;
            this.last = (int) Math.ceil(b / 16.0) + 1;
        }

        private void collect(long chunk, String friendly) {
            List<LivingEntity> candidates = ChunkCensus.candidates(level, chunk, friendly);
            if (candidates.isEmpty()) return;
            for (LivingEntity e : candidates) {
                if (e == npc || !e.isAlive() || e.isRemoved()) {
                    continue;
                }
                double d2 = e.distanceToSqr(px, py, pz);
                if (d2 > band2 || !policy.candidate(npc, e)) {
                    continue;
                }
                if (d2 <= range2) {
                    held.add(e);
                } else {
                    band = true;
                }
            }
        }

        /** 处理下一环，把可以确定顺序的候选（按距离）加到 {@code out}。没有更多环了返回 false。 */
        boolean next(List<LivingEntity> out) {
            if (ring > last) {
                if (held.isEmpty()) {
                    return false;
                }
                held.sort(Comparator.comparingDouble(e -> e.distanceToSqr(px, py, pz)));
                out.addAll(held);
                held.clear();
                return true;
            }
            // Only the built-in policy excludes a whole friendly chunk by construction.
            String friendly = policy == DEFAULT ? npc.ownerKey() : null;
            int r = ring++;
            if (policy == DEFAULT && r > 0 && r <= 8
                    && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.sharedSenses()) {
                for (long chunk : ChunkCensus.occupiedRing(level, cx, cz, r)) collect(chunk, friendly);
            } else {
                for (int x = cx - r; x <= cx + r; x++) {
                    int step = Math.abs(x-cx) == r ? 1 : 2*r;
                    for (int z = cz - r; z <= cz + r; z += step)
                        collect(net.minecraft.world.level.ChunkPos.asLong(x, z), friendly);
                }
            }
            // 下一环里的实体离得至少有 r * 16 格（水平）：比这近的已经全部见过了，可以按距离交出去
            double sure = r * 16.0;
            double sure2 = sure * sure;
            held.sort(Comparator.comparingDouble(e -> e.distanceToSqr(px, py, pz)));
            int n = 0;
            while (n < held.size() && held.get(n).distanceToSqr(px, py, pz) <= sure2) {   // 没见过的至少 r*16 格远（三维距离不小于水平距离）
                n++;
            }
            if (n > 0) {
                out.addAll(held.subList(0, n));
                held.subList(0, n).clear();
            }
            return true;
        }
    }

    /** 策略的视线规则是不是默认的（默认的可以在后台按快照查）。 */
    private static boolean defaultVisible(Policy policy) {
        return DEFAULT_VISIBLE.get(policy.getClass());
    }

    /** 策略的排序是不是默认的（按距离：可以由近到远一圈圈找、找够就停）。 */
    private static boolean defaultScore(Policy policy) {
        return DEFAULT_SCORE.get(policy.getClass());
    }

    // A strong Class-keyed map would pin every old script loader after policy reloads.
    private static ClassValue<Boolean> defaults(String method) {
        return new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                try {
                    return type.getMethod(method,GdynNpc.class,LivingEntity.class).getDeclaringClass()==Policy.class;
                } catch(NoSuchMethodException ex) { return false; }
            }
        };
    }

    /** 现在生效的策略里，这个目标还追不追。 */
    public static boolean keep(GdynNpc npc, LivingEntity current) {
        return policy().keep(npc, current);
    }
}
