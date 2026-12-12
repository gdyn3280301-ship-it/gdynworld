package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 限时的技能修饰（光环、药水、阵地加成）：给一个实体身上某类技能（{@link SkillTags}）的某个属性加一条来源独立的修饰，
 * {@code ticks} 刻后自动撤掉。同一来源再施加只更新数值和截止时间（不叠加）；不动基础值和别的来源。
 * 施加时实体身上已经没有的技能会撤掉这条，新挂上的技能下次施加时补上。
 * <pre>{@code
 * // 每秒一次：12 格内友方的攻击技能射程 ×2，离开范围 30 刻后失效
 * @Update(interval = 20)
 * public void aura(GdynNpc self) {
 *     SkillAuras.around((ServerLevel) self.level(), self.position(), 12, e -> Sides.relation(self, e) == Relation.SELF || Sides.relation(self, e) == Relation.ALLY, "mymod:banner",
 *             SkillTags.ATTACK, SkillAttributes.RANGE, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, 1.0, 30);
 * }
 * }</pre>
 * 冷却上限（{@link SkillAttributes#COOLDOWN}）的修饰从下一轮冷却开始算，正在倒数的这一轮不变。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class SkillAuras {
    private record Key(UUID holder, String source, String attr) {}

    private record Expiry(Key key, long at) {}

    private static final class Applied {
        final List<Skill<?>> skills = new ArrayList<>();
        long until;
    }

    private static final Map<Key, Applied> ACTIVE = new HashMap<>();
    private static final PriorityQueue<Expiry> QUEUE = new PriorityQueue<>((a, b) -> Long.compare(a.at(), b.at()));
    private static long now;

    private SkillAuras() {}

    /** 施加 / 刷新。{@code tag} 为 null 是这个实体的全部技能。 */
    public static void apply(String source, LivingEntity holder, String tag, String attr, AttributeModifier.Operation op, double amount, int ticks) {
        Key key = new Key(holder.getUUID(), source, attr);
        Applied a = ACTIVE.computeIfAbsent(key, k -> new Applied());
        List<Skill<?>> current = tag == null ? Skills.of(holder) : Skills.withTag(holder, tag);
        for (Skill<?> s : a.skills) {
            if (!current.contains(s)) {
                s.attributes().remove(attr, source);   // 这个技能已经不在了（或者换了）
            }
        }
        a.skills.clear();
        for (Skill<?> s : current) {
            s.attributes().modify(attr, source, op, amount);
            a.skills.add(s);
        }
        a.until = now + Math.max(1, ticks);
        QUEUE.add(new Expiry(key, a.until));
    }

    /** 范围里（球形）满足 {@code who} 的实体都施加 / 刷新一次。 */
    public static void around(ServerLevel level, Vec3 center, double radius, Predicate<LivingEntity> who, String source, String tag,
                              String attr, AttributeModifier.Operation op, double amount, int ticks) {
        double r2 = radius * radius;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new net.minecraft.world.phys.AABB(center, center).inflate(radius),
                e -> e.isAlive() && e.position().distanceToSqr(center) <= r2 && who.test(e))) {
            apply(source, e, tag, attr, op, amount, ticks);
        }
    }

    /** 提前撤掉这个来源在这个实体上的这条修饰。 */
    public static void remove(String source, LivingEntity holder, String attr) {
        drop(new Key(holder.getUUID(), source, attr));
    }

    /** 还剩多少刻（没有是 0）。 */
    public static long remaining(String source, LivingEntity holder, String attr) {
        Applied a = ACTIVE.get(new Key(holder.getUUID(), source, attr));
        return a == null ? 0 : Math.max(0, a.until - now);
    }

    private static void drop(Key key) {
        Applied a = ACTIVE.remove(key);
        if (a != null) {
            for (Skill<?> s : a.skills) {
                s.attributes().remove(key.attr(), key.source());
            }
        }
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        now++;
        while (!QUEUE.isEmpty() && QUEUE.peek().at() <= now) {
            Expiry x = QUEUE.poll();
            Applied a = ACTIVE.get(x.key());
            if (a != null && a.until == x.at()) {   // 刷新过的旧记录跳过
                drop(x.key());
            }
        }
    }
}
