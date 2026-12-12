package com.gaodynasty.gdynworld.api.script;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 选择树的一个参数节点（{@link SelectionSpec} 里串起来）。
 * <pre>{@code
 * Select.units("targets").alive().enemies().healthAbove(10).exactly(5).unique()
 * Select.mode("mode").branch("enemy", Select.units("targets")...).branch("ally", ...)
 * Select.building("home")
 * Select.point("at").within(12)
 * Select.task("site").ofKind("lordera:dig")          // 直接选一个已有任务（比如正在挖的工地）去加入
 * Select.units("t").where((owner, c) -> ...)          // 自定义规则：(所属者, 候选) -> Usable，每选一个问服务端一次
 * }</pre>
 * 数量：{@link #exactly} / {@link #min} / {@link #max}。到了 min 就能确认（还能接着选），到了 max 自动结束——这就是「循环」。
 * 声明式规则（存活、敌我、血量、距离、不重复）客户端即时判断；{@link #where} 只能服务端判断。确认时服务端一律再复核。
 */
public final class Select {
    public enum Kind { UNITS, BUILDING, POINT, MODE, TASK, VALUE, OPTION }

    /**
     * 选项节点的一项：稳定 ID、显示名（语言键）、补充说明（比如「1/2」）、颜色（0 = 技能的颜色）、不能选的原因（空 = 能选）。
     */
    public record Option(String id, String name, String detail, int color, String reason) {
        public static Option of(String id, String name) {
            return new Option(id, name, "", 0, "");
        }

        public Option detail(String text) {
            return new Option(id, name, text, color, reason);
        }

        public Option color(int argb) {
            return new Option(id, name, detail, argb, reason);
        }

        /** 不能选（灰掉并说原因）。 */
        public Option disabled(String reasonKey) {
            return new Option(id, name, detail, color, reasonKey == null ? "" : reasonKey);
        }
    }

    final String id;
    final Kind kind;
    int min = 1, max = 1;
    final List<String> rules = new ArrayList<>();
    final Map<String, List<Select>> branches = new LinkedHashMap<>();
    String taskKind = "";
    /** 选项节点：服务端按所属对象列出选项（不同步给客户端，菜单由服务端按它展开）。 */
    java.util.function.Function<Object, List<Option>> options;
    /** 服务端：这个节点拿到上一层传下来的参数后的判断和自己的逻辑（不同步给客户端）。 */
    java.util.function.Function<Selecting<Object>, Usable> check;
    java.util.function.Consumer<Selecting<Object>> apply;

    private Select(String id, Kind kind) {
        this.id = id;
        this.kind = kind;
    }

    public static Select units(String id) {
        return new Select(id, Kind.UNITS);
    }

    public static Select enemyUnits(String id) {
        return units(id).alive().enemies();
    }

    public static Select alliedUnits(String id) {
        return units(id).alive().allies();
    }

    public static Select building(String id) {
        return new Select(id, Kind.BUILDING);
    }

    public static Select point(String id) {
        return new Select(id, Kind.POINT);
    }

    /** 点节点使用光标命中的实际方块中心。服务端仍按普通点参数验证。 */
    public static Select block(String id) {
        Select node = point(id);
        node.rules.add("block");
        return node;
    }

    /** 选一个模式（瞄准时 ←/→ 切换，左键确认），每个模式可以接自己的一串后续节点。 */
    public static Select mode(String id) {
        return new Select(id, Kind.MODE);
    }

    /** 一个值（字符串：高度、材料 id……），由客户端的输入层直接填，不用瞄准。 */
    public static Select value(String id) {
        return new Select(id, Kind.VALUE);
    }

    /**
     * 从一组选项里选一个（比如建筑的职位）。选项由 {@link #from} 按所属对象给出；交互菜单里每个选项列成一项，
     * 选中的选项 ID 作为这个节点的值（字符串）。
     */
    public static Select option(String id) {
        return new Select(id, Kind.OPTION);
    }

    /** 选项节点：按所属对象（建筑、NPC）列出选项。 */
    @SuppressWarnings("unchecked")
    public <O> Select from(java.util.function.Function<O, List<Option>> provider) {
        this.options = (java.util.function.Function<Object, List<Option>>) (Object) provider;
        return this;
    }

    public java.util.function.Function<Object, List<Option>> optionsFn() {
        return options;
    }

    /** 选一个已有的共享任务去加入（比如点一个正在挖的工地）。 */
    public static Select task(String id) {
        return new Select(id, Kind.TASK);
    }

    public Select branch(String value, Select... then) {
        branches.put(value, List.of(then));
        return this;
    }

    public Select ofKind(String taskKind) {
        this.taskKind = taskKind;
        return this;
    }

    public Select exactly(int n) {
        min = max = Math.max(1, n);
        return this;
    }

    /** 选到下限即可确认，选到上限时结束。下限为 0 时可直接跳过。 */
    public Select between(int minimum, int maximum) {
        if (minimum < 0 || maximum < 1 || minimum > maximum) {
            throw new IllegalArgumentException("Selection requires 0 <= minimum <= maximum and maximum >= 1");
        }
        min = minimum;
        max = maximum;
        return this;
    }

    /** 可以不选（0 个）。 */
    public Select optional() {
        min = 0;
        return this;
    }

    public Select min(int n) {
        min = Math.max(1, n);
        max = Math.max(max, min);
        return this;
    }

    public Select max(int n) {
        max = Math.max(1, n);
        min = Math.min(min, max);
        return this;
    }

    public Select alive() { rules.add("alive"); return this; }
    public Select enemies() { rules.add("enemies"); return this; }
    public Select allies() { rules.add("allies"); return this; }
    public Select npcs() { rules.add("npcs"); return this; }
    public Select unique() { rules.add("unique"); return this; }
    public Select healthAbove(float v) { rules.add("health>" + v); return this; }
    public Select healthBelow(float v) { rules.add("health<" + v); return this; }
    /** 离发动者不超过这么远（格）。 */
    public Select within(double range) { rules.add("within:" + range); return this; }
    /** 自定义规则（服务端判断）。 */
    private final List<java.util.function.BiFunction<Object, Object, Usable>> wheres = new ArrayList<>();

    /** 自定义规则：{@code (所属者, 候选) -> Usable}；候选是 LivingEntity / BuildingInstance / Vec3 / 任务 ID。只在服务端判断。 */
    @SuppressWarnings("unchecked")
    public <O> Select where(java.util.function.BiFunction<O, Object, Usable> rule) {
        rules.add("where:" + wheres.size());
        wheres.add((java.util.function.BiFunction<Object, Object, Usable>) (Object) rule);
        return this;
    }

    /** 引擎用：第 {@code i} 条自定义规则。 */
    @org.jetbrains.annotations.Nullable
    public java.util.function.BiFunction<Object, Object, Usable> whereRule(int i) {
        return i >= 0 && i < wheres.size() ? wheres.get(i) : null;
    }

    /**
     * 服务端判断：这个节点的值选好、规则过了以后，拿整份参数（上一层传下来的发动者和其他节点的值）判断，不行就拒绝整次请求。
     */
    @SuppressWarnings("unchecked")
    public <O> Select check(java.util.function.Function<Selecting<O>, Usable> fn) {
        this.check = (java.util.function.Function<Selecting<Object>, Usable>) (Object) fn;
        return this;
    }

    /** 服务端逻辑：判断过了以后可以改参数（剔发动者、改值、换目标），再传给下一个节点。 */
    @SuppressWarnings("unchecked")
    public <O> Select apply(java.util.function.Consumer<Selecting<O>> fn) {
        this.apply = (java.util.function.Consumer<Selecting<Object>>) (Object) fn;
        return this;
    }

    public java.util.function.Function<Selecting<Object>, Usable> checkFn() { return check; }
    public java.util.function.Consumer<Selecting<Object>> applyFn() { return apply; }

    // ---- 序列化（同步给客户端、服务端复核用）----

    public String id() { return id; }
    public Kind kind() { return kind; }
    public int min() { return min; }
    public int max() { return max; }
    public List<String> rules() { return rules; }
    public Map<String, List<Select>> branches() { return branches; }
    public String taskKind() { return taskKind; }

    /** 客户端：服务端按所属者展开好的选项（行为树询问里的选项节点；技能的选项节点走交互菜单，这里是空的）。 */
    List<Option> listed = List.of();

    public List<Option> listed() { return listed; }

    CompoundTag save() {
        return save(null);
    }

    /** {@code owner} 不为空时，选项节点按它展开选项一起发出去（询问用）。 */
    CompoundTag save(@org.jetbrains.annotations.Nullable Object owner) {
        CompoundTag t = new CompoundTag();
        if (owner != null && kind == Kind.OPTION && options != null) {
            ListTag opts = new ListTag();
            for (Option o : options.apply(owner)) {
                CompoundTag ot = new CompoundTag();
                ot.putString("id", o.id());
                ot.putString("name", o.name());
                ot.putString("detail", o.detail());
                ot.putInt("color", o.color());
                ot.putString("reason", o.reason());
                opts.add(ot);
            }
            t.put("opts", opts);
        }
        t.putString("id", id);
        t.putString("kind", kind.name());
        t.putInt("min", min);
        t.putInt("max", max);
        t.putString("task", taskKind);
        ListTag r = new ListTag();
        rules.forEach(s -> r.add(StringTag.valueOf(s)));
        t.put("rules", r);
        CompoundTag b = new CompoundTag();
        branches.forEach((k, v) -> b.put(k, SelectionSpec.saveList(v, owner)));
        t.put("branches", b);
        return t;
    }

    static Select load(CompoundTag t) {
        Select s = new Select(t.getString("id"), Kind.valueOf(t.getString("kind")));
        s.min = t.getInt("min");
        s.max = t.getInt("max");
        s.taskKind = t.getString("task");
        t.getList("rules", Tag.TAG_STRING).forEach(x -> s.rules.add(x.getAsString()));
        if (t.contains("opts")) {
            List<Option> opts = new ArrayList<>();
            ListTag l = t.getList("opts", Tag.TAG_COMPOUND);
            for (int i = 0; i < l.size(); i++) {
                CompoundTag o = l.getCompound(i);
                opts.add(new Option(o.getString("id"), o.getString("name"), o.getString("detail"), o.getInt("color"), o.getString("reason")));
            }
            s.listed = List.copyOf(opts);
        }
        CompoundTag b = t.getCompound("branches");
        for (String k : b.getAllKeys()) {
            s.branches.put(k, SelectionSpec.loadList(b.getList(k, Tag.TAG_COMPOUND)));
        }
        return s;
    }
}
