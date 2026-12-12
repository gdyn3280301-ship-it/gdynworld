package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 查一个实体（NPC、玩家、挂了脚本的原版生物）现在有的技能实例（每份挂载各自一份），给外部效果用：
 * 按语义标签筛（{@link SkillTags}，带上级：按「攻击」筛也能筛到近战），读或改技能属性（射程、冷却上限……，见 {@link SkillAttributes}）。
 * <pre>{@code
 * for (Skill<?> s : Skills.withTag(ally, SkillTags.ATTACK)) {
 *     s.attributes().modify(SkillAttributes.RANGE, "mymod:aura", AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, 1.0);   // 射程 ×2
 * }
 * Skills.onUsed("mymod:echo", u -> { if (u.hasTag(SkillTags.HEAL)) ... });            // 谁放了治疗技能（生效时）
 * // 「要打过来了」不在这里：技能的子行为发预告（Intents），被打的一方在 onThreat 里收到
 * }</pre>
 * 光环这种「在范围里就有、离开或到期就撤」的修饰用 {@link SkillAuras}。
 */
public final class Skills {
    /** 技能生效了（扣了消耗、开始冷却的那一刻）。{@code owner} 是技能所在的对象：NPC、玩家、原版生物或建筑。 */
    public record Used(Object owner, Skill<?> skill) {
        public boolean hasTag(String tag) {
            return skill.hasTag(tag);
        }
    }

    /** 带技能的实体和它的一个技能。 */
    public record Owned(LivingEntity owner, Skill<?> skill) {}

    private static final Map<String, Consumer<Used>> USED = new LinkedHashMap<>();
    private static volatile boolean anyUsed;

    private Skills() {}

    public static List<Skill<?>> of(GdynNpc npc) {
        return ScriptRuntime.npcSkills(npc);
    }

    /** 任何实体：NPC、玩家、挂了脚本的原版生物（没挂脚本的是空）。 */
    public static List<Skill<?>> of(LivingEntity entity) {
        return ScriptRuntime.skillsOf(entity);
    }

    public static List<Skill<?>> withTag(LivingEntity entity, String tag) {
        List<Skill<?>> out = new ArrayList<>();
        for (Skill<?> s : of(entity)) {
            if (s.hasTag(tag)) {
                out.add(s);
            }
        }
        return out;
    }

    /** 有没有这类技能。 */
    public static boolean has(LivingEntity entity, String tag) {
        for (Skill<?> s : of(entity)) {
            if (s.hasTag(tag)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 范围里（球形）满足 {@code who} 的实体身上带这个标签的技能（{@code tag} 为 null 就是全部）。查一次区域实体，
     * 定时效果（光环）请按间隔调，别每刻调。
     */
    public static List<Owned> near(ServerLevel level, Vec3 center, double radius, Predicate<LivingEntity> who, @Nullable String tag) {
        List<Owned> out = new ArrayList<>();
        double r2 = radius * radius;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(center, center).inflate(radius),
                e -> e.isAlive() && e.position().distanceToSqr(center) <= r2 && who.test(e))) {
            for (Skill<?> s : of(e)) {
                if (tag == null || s.hasTag(tag)) {
                    out.add(new Owned(e, s));
                }
            }
        }
        return out;
    }

    // ---- 事件 ----

    public static synchronized void onUsed(String id, Consumer<Used> listener) {
        USED.put(id, listener);
        anyUsed = true;
    }

    public static synchronized void remove(String id) {
        USED.remove(id);
        anyUsed = !USED.isEmpty();
    }

    /** 核心用：技能生效了。没人听直接返回。 */
    public static void fireUsed(Object owner, Skill<?> skill) {
        if (!anyUsed) {
            return;
        }
        List<Consumer<Used>> list;
        synchronized (Skills.class) {
            list = List.copyOf(USED.values());
        }
        Used u = new Used(owner, skill);
        for (Consumer<Used> l : list) {
            try {
                l.accept(u);
            } catch (RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().error("skill listener failed", e);
            }
        }
    }
}
