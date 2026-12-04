package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.entity.ai.attributes.AttributeModifier;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一个技能实例的属性（每份挂载各自一份）：按属性 ID 存<b>基础值</b>和来源独立的<b>修饰</b>，有效值只在基础值或修饰变了时重算。
 * 修饰的算法和原版属性一样（{@link AttributeModifier.Operation}）：先加 {@code ADD_VALUE}，再乘 (1 + Σ{@code ADD_MULTIPLIED_BASE})，
 * 最后逐个乘 (1 + {@code ADD_MULTIPLIED_TOTAL})。同一来源再加只替换自己那条。
 * <ul>
 *   <li>{@link #COOLDOWN}：一轮冷却要攒的进度（计时冷却就是刻数）。注解 {@code @Effect(cooldown = 300)} 填基础值；</li>
 *   <li>{@link #RANGE}：射程（格）。注解 {@code @Effect(range = 8)} 填基础值；选择节点没写 {@code .within(...)} 时默认用它；</li>
 *   <li>脚本可以用自己的 ID 存别的数（一个技能要用几处范围，比如爆炸半径 {@code "mymod:radius"}），都走同一套修饰。</li>
 * </ul>
 * <pre>{@code
 * // 光环：附近友方的攻击类技能射程 ×2（来源独立，离开时撤掉，不动基础值和别的来源）
 * for (Skill<?> s : Skills.of(ally)) {
 *     if (s.hasTag("attack")) s.attributes().modify(SkillAttributes.RANGE, "mymod:aura", AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, 1.0);
 * }
 * }</pre>
 * <b>存储是 SoA</b>：每个属性一列（基础值、有效值、脏标记、修饰），每个技能实例一个槽位；技能摘掉时槽位放回去给别人用。
 * 读有效值是一次数组读（脏了才重算）。
 */
public final class SkillAttributes {
    public static final String COOLDOWN = "lordera:cooldown";
    public static final String RANGE = "lordera:range";

    private record Mod(AttributeModifier.Operation op, double amount) {}

    /** 一个属性的一列。 */
    private static final class Column {
        double[] base = new double[0];
        double[] effective = new double[0];
        boolean[] set = new boolean[0];
        boolean[] dirty = new boolean[0];
        /** 修饰很少，按槽位存（没有就是 null）。 */
        Map<String, Mod>[] mods = newMods(0);

        @SuppressWarnings("unchecked")
        static Map<String, Mod>[] newMods(int n) {
            return new Map[n];
        }

        void grow(int size) {
            base = Arrays.copyOf(base, size);
            effective = Arrays.copyOf(effective, size);
            set = Arrays.copyOf(set, size);
            dirty = Arrays.copyOf(dirty, size);
            mods = Arrays.copyOf(mods, size);
        }

        void clear(int slot) {
            base[slot] = 0;
            effective[slot] = 0;
            set[slot] = false;
            dirty[slot] = false;
            mods[slot] = null;
        }
    }

    private static final Map<String, Column> COLUMNS = new HashMap<>();
    private static int capacity;
    private static int used;
    private static int[] free = new int[0];
    private static int freeCount;

    private int slot;

    public SkillAttributes() {
        synchronized (SkillAttributes.class) {
            if (freeCount > 0) {
                slot = free[--freeCount];
            } else {
                if (used == capacity) {
                    capacity = Math.max(16, capacity * 2);
                    for (Column c : COLUMNS.values()) {
                        c.grow(capacity);
                    }
                    free = Arrays.copyOf(free, capacity);
                }
                slot = used++;
            }
        }
    }

    private static Column column(String id) {
        return COLUMNS.computeIfAbsent(id, k -> {
            Column c = new Column();
            c.grow(capacity);
            return c;
        });
    }

    /** 有效值（基础值加上所有修饰）；没设过是 0。 */
    public double get(String id) {
        Column c = COLUMNS.get(id);
        if (c == null || slot < 0 || !c.set[slot]) {
            return 0;
        }
        if (c.dirty[slot]) {
            double add = c.base[slot], mulBase = 0, total = 1;
            Map<String, Mod> mods = c.mods[slot];
            if (mods != null) {
                for (Mod m : mods.values()) {
                    switch (m.op()) {
                        case ADD_VALUE -> add += m.amount();
                        case ADD_MULTIPLIED_BASE -> mulBase += m.amount();
                        case ADD_MULTIPLIED_TOTAL -> total *= 1 + m.amount();
                    }
                }
            }
            c.effective[slot] = Math.max(0, add * (1 + mulBase) * total);
            c.dirty[slot] = false;
        }
        return c.effective[slot];
    }

    public double base(String id) {
        Column c = COLUMNS.get(id);
        return c != null && slot >= 0 && c.set[slot] ? c.base[slot] : 0;
    }

    /** 设过基础值没有（注解只在没设过时填）。 */
    public boolean has(String id) {
        Column c = COLUMNS.get(id);
        return c != null && slot >= 0 && c.set[slot];
    }

    public void setBase(String id, double value) {
        if (slot < 0) {
            return;
        }
        Column c = column(id);
        c.base[slot] = value;
        c.set[slot] = true;
        c.dirty[slot] = true;
    }

    /** 加一条修饰（同一来源再加只替换自己那条）。 */
    public void modify(String id, String source, AttributeModifier.Operation op, double amount) {
        if (slot < 0) {
            return;
        }
        Column c = column(id);
        if (c.mods[slot] == null) {
            c.mods[slot] = new LinkedHashMap<>();
        }
        c.mods[slot].put(source, new Mod(op, amount));
        c.set[slot] = true;
        c.dirty[slot] = true;
    }

    /** 撤掉一个来源在这个属性上的修饰。 */
    public void remove(String id, String source) {
        Column c = COLUMNS.get(id);
        if (c != null && slot >= 0 && c.mods[slot] != null && c.mods[slot].remove(source) != null) {
            c.dirty[slot] = true;
        }
    }

    /** 撤掉一个来源在所有属性上的修饰。 */
    public void removeSource(String source) {
        if (slot < 0) {
            return;
        }
        for (Column c : COLUMNS.values()) {
            if (c.mods[slot] != null && c.mods[slot].remove(source) != null) {
                c.dirty[slot] = true;
            }
        }
    }

    /** 引擎用：技能摘掉了，槽位放回去（之后这份属性读出来都是 0）。 */
    public void release() {
        if (slot < 0) {
            return;
        }
        synchronized (SkillAttributes.class) {
            for (Column c : COLUMNS.values()) {
                c.clear(slot);
            }
            free[freeCount++] = slot;
        }
        slot = -1;
    }
}
