package com.gaodynasty.gdynworld.api.script;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 组件 ID（语义）：标签就是不带行为的组件。技能（{@code @Effect(tags = {Parts.MELEE})}）、脚本（{@code @Script(tags)}）、组件（{@link Part}）共用一套。标签可以有上级：近战算攻击，所以按「攻击」筛也能筛到近战技能；
 * 一个技能可以写好几个（{@code {Parts.RANGED, Parts.AREA}}）。没登记的标签也能用，只是没有上级、没有显示名。
 * 核心的标准标签不带命名空间（{@code "attack"}、{@code "melee"}……，直接写字符串也行）；附属自己的带命名空间（{@code "mymod:fire"}）。
 * <pre>{@code
 * Parts.register("mymod:fire", "part.mymod.fire", Parts.MAGIC);   // 火系算魔法
 * Skills.withTag(npc, Parts.MAGIC);                                         // 含火系技能
 * }</pre>
 */
public final class Parts {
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
    /** 连击：每一下都算数，不看原版受伤后那半秒的无敌，也不让别的攻击因为它打不进去。机枪、火焰、多段斩用。 */
    public static final String RAPID = "rapid";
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
        register(ATTACK, "part.lordera.attack");
        register(MELEE, "part.lordera.melee", ATTACK);
        register(RANGED, "part.lordera.ranged", ATTACK);
        register(HEAL, "part.lordera.heal");
        register(BUFF, "part.lordera.buff");
        register(DEBUFF, "part.lordera.debuff");
        register(CONTROL, "part.lordera.control", DEBUFF);
        register(DEFENSE, "part.lordera.defense");
        register(MOBILITY, "part.lordera.mobility");
        register(SUMMON, "part.lordera.summon");
        register(MAGIC, "part.lordera.magic");
        register(AREA, "part.lordera.area");
        register(PROJECTILE, "part.lordera.projectile");
        register(UTILITY, "part.lordera.utility");
        register(UNAVOIDABLE, "part.lordera.unavoidable");
        register(RAPID, "part.lordera.rapid");
        register(FIRE, "part.lordera.fire");
        register(EXPLOSION, "part.lordera.explosion", AREA);
        register(LIFESTEAL, "part.lordera.lifesteal");
    }

    private Parts() {}

    /** 登记（再登记同一个 ID 就是改）。上级可以还没登记。 */
    public static synchronized void register(String id, String langKey, String... parents) {
        DEFS.put(id, new Def(id, langKey == null ? "" : langKey, List.of(parents)));
        CLOSURE.clear();
        version++;
    }

    /** 显示名的语言键（没登记的是 null）。 */
    public static synchronized String langKey(String id) {
        Def d = DEFS.get(id);
        return d != null ? d.langKey() : null;
    }

    /** 显示名：登记了用登记的语言键；没登记的按 {@code part.<命名空间>.<路径>}（不带命名空间的算 lordera），都没有就显示原文。 */
    public static net.minecraft.network.chat.Component name(String id) {
        String key = langKey(id);
        if (key == null || key.isEmpty()) {
            int c = id.indexOf(':');
            key = c < 0 ? "part.lordera." + id : "part." + id.substring(0, c) + "." + id.substring(c + 1).replace('/', '.');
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

    /** 登记变一次加一（{@link PartSet} 据此重算）。 */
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

    // ---- 实体身上的组件 ----

    /** 实体现在有的组件 ID（挂着的脚本的 {@code @Script(tags)}、它们组件的 {@link Part}）。判断上级用 {@link PartSet#has}。 */
    public static PartSet of(net.minecraft.world.entity.LivingEntity entity) {
        Set<String> names = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.partIdsOf(entity);
        return names.isEmpty() ? PartSet.EMPTY : PartSet.of(names.toArray(String[]::new));
    }

    /** 实体有没有这个组件（或者它的下级）：{@code Parts.has(npc, Parts.RANGED)}。 */
    public static boolean has(net.minecraft.world.entity.LivingEntity entity, String part) {
        for (String t : com.gaodynasty.gdynworld.internal.script.ScriptRuntime.partIdsOf(entity)) {
            if (is(t, part)) return true;
        }
        return false;
    }

    /** 实体身上第一个这种组件（子类也算），没有返回 null：{@code Parts.part(npc, Ammo.class)}。 */
    @org.jetbrains.annotations.Nullable
    public static <T> T part(net.minecraft.world.entity.LivingEntity entity, Class<T> type) {
        List<T> all = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.partsOf(entity, type);
        return all.isEmpty() ? null : all.getFirst();
    }

    /** 实体身上这种组件的全部实例（多个脚本、一个脚本里好几份都算）。 */
    public static <T> List<T> parts(net.minecraft.world.entity.LivingEntity entity, Class<T> type) {
        return com.gaodynasty.gdynworld.internal.script.ScriptRuntime.partsOf(entity, type);
    }

    // ---- 物品身上的组件 ----

    /** 物品 ID（脚本物品是脚本里写的 ID，别的是注册名）→ 它的组件 ID（两端都有，进服和重载时同步）。 */
    private static volatile Map<String, Set<String>> itemIds = Map.of();
    /** 物品 ID → 物品脚本对象（只在服务端）。 */
    private static volatile Map<String, ScriptBase> itemScripts = Map.of();

    /** 供脚本引擎内部使用。 */
    public static void engineItems(Map<String, Set<String>> ids, @org.jetbrains.annotations.Nullable Map<String, ScriptBase> scripts) {
        itemIds = Map.copyOf(ids);
        if (scripts != null) itemScripts = Map.copyOf(scripts);
    }

    /** 供脚本引擎内部使用。 */
    public static Map<String, Set<String>> engineItemIds() {
        return itemIds;
    }

    private static String itemKey(net.minecraft.world.item.ItemStack stack) {
        String id = ScriptItem.idOf(stack);
        return id != null && !id.isEmpty() ? id : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /** 物品有没有这个组件（或它的下级）。两端都能用：{@code Parts.has(player.getMainHandItem(), "lordera_combat:gun")}。 */
    public static boolean has(net.minecraft.world.item.ItemStack stack, String part) {
        if (stack.isEmpty()) return false;
        for (String t : itemIds.getOrDefault(itemKey(stack), Set.of())) {
            if (is(t, part)) return true;
        }
        return false;
    }

    /** 物品的全部组件 ID。 */
    public static PartSet of(net.minecraft.world.item.ItemStack stack) {
        Set<String> ids = stack.isEmpty() ? Set.of() : itemIds.getOrDefault(itemKey(stack), Set.of());
        return ids.isEmpty() ? PartSet.EMPTY : PartSet.of(ids.toArray(String[]::new));
    }

    /**
     * 物品脚本里第一个这种组件（只在服务端；物品脚本一种物品一个对象，每个物品堆自己的状态用 {@code Param.onItem()} 存）。
     * 没有返回 null。
     */
    @org.jetbrains.annotations.Nullable
    public static <T> T part(net.minecraft.world.item.ItemStack stack, Class<T> type) {
        ScriptBase script = stack.isEmpty() ? null : itemScripts.get(itemKey(stack));
        if (script == null) return null;
        if (type.isInstance(script)) return type.cast(script);
        for (var ref : com.gaodynasty.gdynworld.internal.script.ScriptInherit.parts(script.getClass())) {
            Object o = ref.of(script);
            if (type.isInstance(o)) return type.cast(o);
        }
        return null;
    }

    /** 物品脚本对象本身（只在服务端），没有返回 null。 */
    @org.jetbrains.annotations.Nullable
    public static ScriptBase script(net.minecraft.world.item.ItemStack stack) {
        return stack.isEmpty() ? null : itemScripts.get(itemKey(stack));
    }

    // ---- 手持物品的动作（@Action）----

    /** 物品 ID → 它的动作名（两端都有）。 */
    private static volatile Map<String, Set<String>> itemActions = Map.of();
    /** 物品 ID → 动作名 → 方法（只在服务端）。 */
    private static volatile Map<String, Map<String, java.util.function.BiConsumer<net.minecraft.server.level.ServerPlayer, net.minecraft.world.item.ItemStack>>> actionRunners = Map.of();

    /** 供脚本引擎内部使用。 */
    public static void engineActions(Map<String, Set<String>> names,
                                     @org.jetbrains.annotations.Nullable Map<String, Map<String, java.util.function.BiConsumer<net.minecraft.server.level.ServerPlayer, net.minecraft.world.item.ItemStack>>> runners) {
        itemActions = Map.copyOf(names);
        if (runners != null) actionRunners = Map.copyOf(runners);
    }

    /** 供脚本引擎内部使用。 */
    public static Map<String, Set<String>> engineActionNames() {
        return itemActions;
    }

    /** 物品有没有这个动作（两端都能用）。 */
    public static boolean hasAction(net.minecraft.world.item.ItemStack stack, String action) {
        return !stack.isEmpty() && itemActions.getOrDefault(itemKey(stack), Set.of()).contains(action);
    }

    /** 供脚本引擎内部使用：玩家手里的物品做这个动作。返回做没做。 */
    public static boolean engineRunAction(net.minecraft.server.level.ServerPlayer player, net.minecraft.world.InteractionHand hand, String action) {
        var stack = player.getItemInHand(hand);
        if (stack.isEmpty()) return false;
        var runner = actionRunners.getOrDefault(itemKey(stack), Map.of()).get(action);
        if (runner == null) return false;
        runner.accept(player, stack);
        return true;
    }

    // ---- 组件自己用（没继承 ScriptPart 的组件也能用）----

    /** 组件所在的脚本（还没挂上是 null）。继承了 {@link ScriptPart} 的直接 {@code script()}。 */
    @org.jetbrains.annotations.Nullable
    public static Object scriptOf(Object component) {
        return com.gaodynasty.gdynworld.internal.script.Components.scriptOf(component);
    }

    /** 组件名（字段名，组件里的组件是 {@code 外层.里层}）。 */
    public static String nameOf(Object component) {
        return com.gaodynasty.gdynworld.internal.script.Components.nameOf(component);
    }

    /**
     * 给组件的参数一个初始值（玩家改过的存档值照样优先）：{@code final Kitchen oven = Parts.with(new Kitchen(600), Kitchen.RUNS, 8);}
     * 继承了 {@link ScriptPart} 的也可以写 {@code new Kitchen(600).with(Kitchen.RUNS, 8)}。
     */
    public static <C, T> C with(C component, Param<T> param, T value) {
        Param.enginePreset(component, param, param.engineToNumber(value));
        return component;
    }
}
