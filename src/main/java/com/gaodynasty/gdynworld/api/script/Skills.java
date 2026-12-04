package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;

import java.util.List;

/**
 * 查一个 NPC 现在有的技能实例（每份挂载各自一份），给外部效果用：按语义标签筛（{@code @Effect(tags = {"attack"})}），
 * 读或改技能属性（射程、冷却上限……，见 {@link SkillAttributes}）。
 * <pre>{@code
 * for (Skill<?> s : Skills.withTag(ally, "attack")) {
 *     s.attributes().modify(SkillAttributes.RANGE, "mymod:aura", AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, 1.0);   // 射程 ×2
 * }
 * }</pre>
 */
public final class Skills {
    private Skills() {}

    public static List<Skill<?>> of(GdynNpc npc) {
        return ScriptRuntime.npcSkills(npc);
    }

    public static List<Skill<?>> withTag(GdynNpc npc, String tag) {
        return of(npc).stream().filter(s -> s.hasTag(tag)).toList();
    }
}
