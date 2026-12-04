package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import net.minecraft.world.entity.LivingEntity;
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
 * LivingEntity enemy = Targeting.find(npc);       // 按现在生效的策略找一个
 * }</pre>
 * 空闲主动寻敌本身是内置规则脚本 {@code core:BasicCombat} 登记的反应（{@link Reactions}），关掉它 NPC 就不会自己去找敌人，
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
            return Fight.isEnemy(npc, e);
        }

        /** 视线条件（默认要看得见；走原版 {@code Sensing}，同一刻同一对只算一次）。单独拆开，只对排在最前面的几个候选查。 */
        default boolean visible(GdynNpc npc, LivingEntity e) {
            return npc.getSensing().hasLineOfSight(e);
        }

        /** 优先顺序：小的先（默认按距离平方，最近的先）。 */
        default double score(GdynNpc npc, LivingEntity e) {
            return e.distanceToSqr(npc);
        }

        /** 已经锁定的目标还追不追（默认：活着、在两倍范围内）。 */
        default boolean keep(GdynNpc npc, LivingEntity current) {
            double keep = range(npc) * 2;
            return current.isAlive() && !current.isRemoved() && current.distanceToSqr(npc) <= keep * keep;
        }
    }

    /** 默认策略：范围内最近的、看得见的敌人；锁定的在两倍范围内一直追。 */
    public static final Policy DEFAULT = new Policy() {};

    private record Entry(String id, int priority, Policy policy) {}

    private static final List<Entry> POLICIES = new ArrayList<>();

    /** 登记一个策略（同 ID 替换）；优先级最高的生效。 */
    public static synchronized void use(String id, int priority, Policy policy) {
        POLICIES.removeIf(e -> e.id.equals(id));
        POLICIES.add(new Entry(id, priority, policy));
        POLICIES.sort(Comparator.comparingInt(Entry::priority).reversed());
    }

    /** 撤掉一个策略。 */
    public static synchronized void remove(String id) {
        POLICIES.removeIf(e -> e.id.equals(id));
    }

    /** 现在生效的策略（没人登记就是默认的）。 */
    public static synchronized Policy policy() {
        return POLICIES.isEmpty() ? DEFAULT : POLICIES.get(0).policy;
    }

    /** 按现在生效的策略找一个新目标（没有就是 null）。 */
    @Nullable
    public static LivingEntity find(GdynNpc npc) {
        return find(npc, policy());
    }

    /**
     * 按这个策略找：区块普查（{@link ChunkCensus}，附近的 NPC 共用同一份）里范围内的实体 → 候选资格 → 按 score 排 →
     * 从前往后查视线，第一个看得见的就是。视线只查到找到为止，不对所有候选查。
     */
    @Nullable
    public static LivingEntity find(GdynNpc npc, Policy policy) {
        double range = policy.range(npc);
        if (range <= 0 || !(npc.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return null;
        }
        List<LivingEntity> found = ChunkCensus.around(level, npc.position(), range, e -> e != npc && policy.candidate(npc, e));
        if (found.isEmpty()) {
            return null;
        }
        found.sort(Comparator.comparingDouble(e -> policy.score(npc, e)));
        for (LivingEntity e : found) {
            if (policy.visible(npc, e)) {
                return e;
            }
        }
        return null;
    }

    /** 现在生效的策略里，这个目标还追不追。 */
    public static boolean keep(GdynNpc npc, LivingEntity current) {
        return policy().keep(npc, current);
    }
}
