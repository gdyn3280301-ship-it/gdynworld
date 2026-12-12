package com.gaodynasty.gdynworld.api.script;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 技能的语义标签（{@code @Effect(tags = {SkillTags.MELEE})}）。标签可以有上级：近战算攻击，所以按「攻击」筛也能筛到近战技能；
 * 一个技能可以写好几个（{@code {SkillTags.RANGED, SkillTags.AREA}}）。没登记的标签也能用，只是没有上级、没有显示名。
 * 核心的标准标签不带命名空间（{@code "attack"}、{@code "melee"}……，直接写字符串也行）；附属自己的带命名空间（{@code "mymod:fire"}）。
 * <pre>{@code
 * SkillTags.register("mymod:fire", "skill_tag.mymod.fire", SkillTags.MAGIC);   // 火系算魔法
 * Skills.withTag(npc, SkillTags.MAGIC);                                         // 含火系技能
 * }</pre>
 */
public final class SkillTags {
    /** 攻击（伤害敌人）。 */
    public static final String ATTACK = "attack";
    public static final String MELEE = "melee";
    public static final String RANGED = "ranged";
    /** 恢复（治疗、回资源）。 */
    public static final String HEAL = "heal";
    /** 增益 / 减益 / 控制（定身、减速、击飞）。 */
    public static final String BUFF = "buff";
    public static final String DEBUFF = "debuff";
    public static final String CONTROL = "control";
    /** 防御（护盾、减伤）。 */
    public static final String DEFENSE = "defense";
    /** 位移（冲刺、闪现、传送）。 */
    public static final String MOBILITY = "mobility";
    /** 召唤。 */
    public static final String SUMMON = "summon";
    /** 魔法（法力、法阵）。 */
    public static final String MAGIC = "magic";
    /** 范围 / 投射物（形状，常和别的标签一起写）。 */
    public static final String AREA = "area";
    public static final String PROJECTILE = "projectile";
    /** 生产、工具类（挖、建、搬）。 */
    public static final String UTILITY = "utility";

    /** 必中：预告带它时，躲闪这类反应默认不躲（各脚本自己决定认不认）。 */
    public static final String UNAVOIDABLE = "unavoidable";
    /** 伤害语义（{@link Damage}）：火焰、爆炸、吸血。 */
    public static final String FIRE = "fire";
    public static final String EXPLOSION = "explosion";
    public static final String LIFESTEAL = "lifesteal";

    /** 一条登记（同步给客户端用）。 */
    public record Def(String id, String langKey, List<String> parents) {}

    private static final Map<String, Def> DEFS = new LinkedHashMap<>();
    /** 标签 → 位号（第一次见到就分一个，没登记的也有）。 */
    private static final Map<String, Integer> BITS = new HashMap<>();
    /** 位号 → 它和所有上级的位（缓存；登记变了清掉）。 */
    private static final Map<Integer, long[]> CLOSURE = new HashMap<>();
    private static volatile int version;

    static {
        register(ATTACK, "skill_tag.lordera.attack");
        register(MELEE, "skill_tag.lordera.melee", ATTACK);
        register(RANGED, "skill_tag.lordera.ranged", ATTACK);
        register(HEAL, "skill_tag.lordera.heal");
        register(BUFF, "skill_tag.lordera.buff");
        register(DEBUFF, "skill_tag.lordera.debuff");
        register(CONTROL, "skill_tag.lordera.control", DEBUFF);
        register(DEFENSE, "skill_tag.lordera.defense");
        register(MOBILITY, "skill_tag.lordera.mobility");
        register(SUMMON, "skill_tag.lordera.summon");
        register(MAGIC, "skill_tag.lordera.magic");
        register(AREA, "skill_tag.lordera.area");
        register(PROJECTILE, "skill_tag.lordera.projectile");
        register(UTILITY, "skill_tag.lordera.utility");
        register(UNAVOIDABLE, "skill_tag.lordera.unavoidable");
        register(FIRE, "skill_tag.lordera.fire");
        register(EXPLOSION, "skill_tag.lordera.explosion", AREA);
        register(LIFESTEAL, "skill_tag.lordera.lifesteal");
    }

    private SkillTags() {}

    /** 登记（再登记同一个 ID 就是改）。上级可以还没登记。 */
    public static synchronized void register(String id, String langKey, String... parents) {
        DEFS.put(id, new Def(id, langKey, List.of(parents)));
        CLOSURE.clear();
        version++;
    }

    /** 显示名的语言键（没登记的是 null）。 */
    public static synchronized String langKey(String id) {
        Def d = DEFS.get(id);
        return d != null ? d.langKey() : null;
    }

    /** 显示名：登记了用登记的语言键；没登记的按 {@code skill_tag.<命名空间>.<路径>}（不带命名空间的算 lordera），都没有就显示原文。 */
    public static net.minecraft.network.chat.Component name(String id) {
        String key = langKey(id);
        if (key == null) {
            int c = id.indexOf(':');
            key = c < 0 ? "skill_tag.lordera." + id : "skill_tag." + id.substring(0, c) + "." + id.substring(c + 1).replace('/', '.');
        }
        return net.minecraft.network.chat.Component.translatableWithFallback(key, id);
    }

    /** 全部登记（引擎同步用）。 */
    public static synchronized List<Def> defs() {
        return List.copyOf(DEFS.values());
    }

    public static synchronized Set<String> all() {
        return Collections.unmodifiableSet(new HashSet<>(DEFS.keySet()));
    }

    /** 登记变一次加一（{@link TagSet} 据此重算）。 */
    public static int version() {
        return version;
    }

    /** 标签的位号（没见过的现分一个）。 */
    public static synchronized int bit(String tag) {
        Integer b = BITS.get(tag);
        if (b == null) {
            b = BITS.size();
            BITS.put(tag, b);
        }
        return b;
    }

    /** {@code tag} 是不是 {@code ancestor}（相同或者是它的下级）。 */
    public static boolean is(String tag, String ancestor) {
        int a = bit(ancestor);
        long[] c = closure(bit(tag));
        return (a >>> 6) < c.length && (c[a >>> 6] & (1L << a)) != 0;
    }

    /** 引擎用：{@code into} 并上 {@code tag} 和它所有上级的位，返回（可能是新的）数组。 */
    static long[] orClosure(String tag, long[] into) {
        long[] c = closure(bit(tag));
        long[] out = into.length >= c.length ? into : java.util.Arrays.copyOf(into, c.length);
        for (int i = 0; i < c.length; i++) {
            out[i] |= c[i];
        }
        return out;
    }

    private static synchronized long[] closure(int bit) {
        long[] c = CLOSURE.get(bit);
        if (c == null) {
            Set<String> names = new HashSet<>();
            collect(nameOf(bit), names);
            c = new long[0];
            for (String n : names) {
                int b = bit(n);
                if ((b >>> 6) >= c.length) {
                    c = java.util.Arrays.copyOf(c, (b >>> 6) + 1);
                }
                c[b >>> 6] |= 1L << b;
            }
            CLOSURE.put(bit, c);
        }
        return c;
    }

    private static String nameOf(int bit) {
        for (var e : BITS.entrySet()) {
            if (e.getValue() == bit) {
                return e.getKey();
            }
        }
        return "";
    }

    private static void collect(String tag, Set<String> out) {
        if (!out.add(tag)) {
            return;   // 环
        }
        Def d = DEFS.get(tag);
        if (d != null) {
            for (String p : d.parents()) {
                collect(p, out);
            }
        }
    }
}
