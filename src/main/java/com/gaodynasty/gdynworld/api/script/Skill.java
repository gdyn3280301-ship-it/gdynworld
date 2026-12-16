package com.gaodynasty.gdynworld.api.script;

import org.jetbrains.annotations.Nullable;

/**
 * 技能，也是组件（{@link ScriptPart}）：能带 {@code Param}、{@code @Update}、钩子和别的组件。两种放法，底层一样：
 * <ul>
 *   <li><b>字段</b>：{@code final Fireball meteor = new Fireball(0.4);}，技能 ID 是字段名（{@code meteor}），同一个技能类可以放好几份，
 *       构造参数给每份不一样的常量，{@code .with(Fireball.POWER, 5.0)} 给参数初始值。技能类写在哪个文件都行，哪个脚本都能拿来用；</li>
 *   <li><b>内部类</b>（简写）：脚本里的内部类标上 {@link Effect}，技能 ID 是类名，引擎替你建一份。</li>
 * </ul>
 * 每次脚本挂载各是一份，各 NPC 或建筑独立维护状态。
 * <p>
 * <b>声明</b>（冷却、射程、目标、颜色、消耗……）每一项都是一个可以重写的方法，默认实现就是注解的默认值。
 * 两种写法等价：在 {@link Effect} 里写这一项（{@code @Effect(cooldown = 300)}），或者重写同名方法（{@code protected int cooldown() { return 300; }}）。
 * <b>注解里写了的项，不再调用那个方法</b>；没写的才调用方法。挂载时解析一次，结果在 {@link #spec()}，内核只读它，不读注解。
 * <p>
 * <b>身体部位不在技能上声明</b>：技能返回的节点（{@link #task}）自己报要占哪些部位（{@code Nodes.uses} 等），马上生效、不返回节点的不占。
 * <p>
 * 重写 {@link #cast} / {@link #task} 实现效果，{@link #selection} 写选择树（框选多个人整批放时用；单个 NPC 要问玩家也可以在任务树里用询问节点 {@code Tasks.ask}，节点写法一样）。
 * 冷却上限、射程是技能属性（{@link #attributes()}），声明只填基础值，外部脚本可以加来源独立的修饰。
 * <p>
 * <b>冷却</b>分两个值：冷却上限（属性 {@link SkillAttributes#COOLDOWN}，一轮开始时取当时的有效值，修饰从下一轮生效）和已经冷却了多少。
 * 默认由内核计时（时间轮，每刻 +1，攒够上限就好了），不重写 {@link #cooled} 就不会调用它。要按别的东西攒（比如击杀）就重写 {@link #cooled}，
 * 返回这一轮已经冷却了多少（可以用 {@link #elapsedTicks}、{@link #killsThisRound}、{@link #addCooldownProgress} 攒的量）。
 *
 * @param <O> 技能所属对象，{@code GdynNpc} 或 {@code BuildingInstance}。
 */
public abstract class Skill<O> extends ScriptPart {
    /** 技能属性（冷却上限、射程，和脚本自己的）。 */
    private final SkillAttributes attributes = new SkillAttributes();

    public final SkillAttributes attributes() {
        return attributes;
    }

    /** 由脚本引擎设置的游戏时间来源。 */
    private java.util.function.LongSupplier clock = () -> 0L;

    // ---- 声明：每项一个方法，默认 = 注解的默认值。注解里写了的项不调用方法 ----

    /** 冷却上限的基础值（计时冷却就是游戏刻）。 */
    protected int cooldown() {
        return 0;
    }

    /** 射程的基础值（格），0 = 不限。 */
    protected double range() {
        return 0;
    }

    /** 要选什么目标（框选整批放时客户端瞄准用；树里写了节点的以树为准）。 */
    protected TargetType target() {
        return TargetType.NONE;
    }

    /** 目标在射程外时先走过去。 */
    protected boolean walkTo() {
        return true;
    }

    /** 颜色（ARGB），0 = 默认紫色。 */
    protected int color() {
        return 0;
    }

    /** 模式 ID（瞄准时 ←/→ 切换）。 */
    protected String[] modes() {
        return new String[0];
    }

    /** 瞄准准星（效果库 ID）。 */
    protected String reticle() {
        return Fx.RETICLE_BRACKETS;
    }

    /** 生效时在施法者身上播的效果（空 = 不播）。 */
    protected String castFx() {
        return Fx.CAST;
    }

    /** 被动技能的触发间隔（游戏刻），0 = 主动技能。 */
    protected int interval() {
        return 0;
    }

    /** 消耗：键 → 数量。键是数据列 ID，{@link #ITEM} 开头是物品，{@link #STOCK} 开头是建筑库存。 */
    protected java.util.Map<String, Double> costs() {
        return java.util.Map.of();
    }

    /** 语义标签（{@link Parts}）。 */
    protected String[] tags() {
        return new String[0];
    }

    /** 任务类型（{@link Work}），空串是没有。 */
    protected String work() {
        return "";
    }

    /** 被动技能也允许手动点。 */
    protected boolean manual() {
        return false;
    }

    /** 交互技能（选中的 NPC 去执行，出现在右键菜单）。 */
    protected boolean interact() {
        return false;
    }

    /** 显示在技能栏里。 */
    protected boolean button() {
        return true;
    }

    /** 交互技能：排在最前（直接右键就是它）。 */
    protected boolean isDefault() {
        return false;
    }

    /** 交互技能：菜单顺序，小的在前。 */
    protected int order() {
        return 0;
    }

    /** 被动技能听令时也自动触发。 */
    protected boolean whileObeying() {
        return false;
    }

    /** 消耗的键：{@code item:} 开头是物品，{@code stock:} 开头是建筑库存，其余是数据列。 */
    public static final String ITEM = "item:", STOCK = "stock:";

    // ---- 解析后的声明（内核只读这个） ----

    /** 挂载时解析好的声明。 */
    public final class Spec {
        TargetType target = TargetType.NONE;
        boolean walkTo = true;
        int color;
        String[] modes = new String[0];
        String reticle = Fx.RETICLE_BRACKETS;
        String castFx = Fx.CAST;
        int interval;
        java.util.Map<String, Double> costs = java.util.Map.of();
        String[] tags = new String[0];
        PartSet tagSet = PartSet.EMPTY;
        String work = "";
        boolean manual, interact, button = true, isDefault, whileObeying;
        int order;

        public TargetType target() {
            return target;
        }

        /** 射程（属性 {@link SkillAttributes#RANGE} 的有效值）。 */
        public double range() {
            return attributes.get(SkillAttributes.RANGE);
        }

        public boolean walkTo() {
            return walkTo;
        }

        public int color() {
            return color;
        }

        public String[] modes() {
            return modes;
        }

        public String reticle() {
            return reticle;
        }

        public String castFx() {
            return castFx;
        }

        public int interval() {
            return interval;
        }

        public boolean passive() {
            return interval > 0;
        }

        public java.util.Map<String, Double> costs() {
            return costs;
        }

        public String[] tags() {
            return tags;
        }

        /** 任务类型，没有是 null。 */
        @org.jetbrains.annotations.Nullable
        public String work() {
            return work.isEmpty() ? null : work;
        }

        /** 写了这个标签，或者写了它的下级（近战算攻击，见 {@link Parts}）。 */
        public boolean hasTag(String tag) {
            return tagSet.has(tag);
        }

        /** 标签（按位判断，见 {@link PartSet}）。 */
        public PartSet tagSet() {
            return tagSet;
        }

        public boolean manual() {
            return manual;
        }

        public boolean interact() {
            return interact;
        }

        public boolean button() {
            return button;
        }

        public boolean isDefault() {
            return isDefault;
        }

        public int order() {
            return order;
        }

        public boolean whileObeying() {
            return whileObeying;
        }
    }

    private final Spec spec = new Spec();

    /** 解析好的声明（挂载前是默认值）。 */
    public final Spec spec() {
        return spec;
    }

    /** 语义标签（外部修饰按它找技能）。 */
    public final boolean hasTag(String tag) {
        return spec.hasTag(tag);
    }

    /**
     * 整批发动：选择结束、根节点筛完以后服务端调一次。默认整批一个共享任务（{@link Casters#together()}）；
     * 重写它可以只派一个人、分组、加入已有任务。没人时直接返回（不建任务、不扣消耗、不进冷却）。
     */
    public void cast(SkillTarget target) {
        Casters<?> participants = target.participants();
        if (participants != null && !participants.isEmpty()) {
            participants.together();
        }
    }

    /**
     * 每个执行者做的事（默认的 {@link #cast(SkillTarget)} 给每个参与者调一次）。执行者是 {@code target.actor(GdynNpc.class)}
     * （建筑技能是 {@code target.actor(BuildingInstance.class)}），其余参数都在 {@code target} 里。
     * <ul>
     *   <li>马上生效的：直接做，返回 null（这时就扣消耗、进冷却）；</li>
     *   <li>要做一会儿的（比如「去仓库卸货」）：返回节点（子树），<b>冷却和消耗在它成功结束时才扣</b>，被打断、失败都不扣。</li>
     * </ul>
     * NPC 的技能返回 NPC 节点（{@code Node}）；玩家技能（{@link PlayerScript} 里的）返回 {@code Behavior<ServerPlayer>}，
     * 通用组合（顺序、并行、计时、守卫……）和 {@link Go} 的移动节点都能用，交给这个玩家自己的执行器跑。
     */
    @Nullable
    public com.gaodynasty.gdynworld.internal.exec.Behavior<?> task(SkillTarget target) {
        return null;
    }

    /**
     * 参数选择树（选什么、几个、什么条件、谁能放）。默认空。
     * 条件写在节点上（{@code Select.units("t").enemies().healthAbove(10)}），自定义条件用 {@code .where((所属者, 候选) -> Usable)}。
     */
    public SelectionSpec selection() {
        return SelectionSpec.root();
    }

    /**
     * 引擎用的完整选择树：{@link #selection} 写的；树里没有节点时，按声明的目标类型生成一个隐式目标节点
     * （客户端照常单目标瞄准，服务端按这个节点复核）。内核只读这棵树。
     */
    public final SelectionSpec tree() {
        SelectionSpec spec = selection();
        if (spec == null) {
            spec = SelectionSpec.root();
        }
        if (spec.nodes().isEmpty() && spec.implicitTarget() == null) {
            Select node = switch (this.spec.target) {
                case UNIT -> Select.units("target");
                case POINT -> Select.point("target");
                case BUILDING -> Select.building("target");
                default -> null;
            };
            spec.implicitTarget(node);
        }
        return spec;
    }

    // ---- 冷却：上限是属性，已经冷却了多少默认由内核计时 ----

    /** 这一轮开始的游戏刻（-1 = 没在冷却）。 */
    private long roundStart = -1;
    /** 这一轮的上限（开始时取的有效值）。 */
    private double roundMax;
    /** 脚本攒的额外进度、这一轮的击杀数。 */
    private double extra;
    private int kills;
    /** 有没有重写 {@link #cooled}（没有就不调用它）。 */
    private boolean customCooldown;
    private java.util.function.BiConsumer<Long, Runnable> scheduler = (at, r) -> {};

    /**
     * 自定义冷却：返回这一轮已经冷却了多少（和上限同一个单位）。<b>重写了才会被调用</b>，不重写就按内核的计时器（每刻 +1）。
     * <pre>{@code
     * @Override protected double cooled() { return killsThisRound() * 100; }   // 上限 300：击杀 3 次好
     * }</pre>
     */
    protected double cooled() {
        return elapsedTicks() + extra;
    }

    /** 这一轮开始到现在的游戏刻。 */
    protected final long elapsedTicks() {
        return roundStart < 0 ? 0 : Math.max(0, clock.getAsLong() - roundStart);
    }

    /** 这一轮里这个发动者自己的击杀数（内核在 NPC 击杀时加）。 */
    protected final int killsThisRound() {
        return kills;
    }

    /** 脚本给这一轮加进度（事件冷却用；计时冷却也能加，相当于减少剩余时间）。 */
    public final void addCooldownProgress(double amount) {
        if (roundStart >= 0) {
            extra += amount;
        }
    }

    /** 已经冷却了多少（这一轮）。 */
    private double progress() {
        return customCooldown ? cooled() : elapsedTicks() + extra;
    }

    /** 冷却好了没有（好了就结束这一轮）。 */
    public final boolean isReady() {
        if (roundStart < 0) {
            return true;
        }
        if (progress() >= roundMax) {
            roundStart = -1;
            return true;
        }
        return false;
    }

    public final void resetCooldown() {
        roundStart = -1;
    }

    /** 引擎用：技能生效了，开始新一轮（上限取现在的有效值，修饰从这一轮起算）。计时冷却在时间轮上登记到点。 */
    public final void startCooldown() {
        roundMax = attributes.get(SkillAttributes.COOLDOWN);
        extra = 0;
        kills = 0;
        if (roundMax <= 0) {
            roundStart = -1;
            return;
        }
        roundStart = clock.getAsLong();
        if (!customCooldown) {
            long start = roundStart;
            scheduler.accept(start + (long) Math.ceil(roundMax), () -> {
                if (roundStart == start) {
                    isReady();   // 时间轮到点：结束这一轮（按钮跟着变）
                }
            });
        }
    }

    /** 引擎用：发动者击杀了一个目标。 */
    public final void recordKill(net.minecraft.world.entity.LivingEntity victim) {
        if (roundStart >= 0) {
            kills++;
            onKill(victim);
        }
    }

    /**
     * 自定义冷却规则：这一轮冷却里，发动者自己击杀了一个目标。默认什么都不做（{@link #killsThisRound} 照样计数）。
     * 重写它按目标推进进度，配合重写 {@link #cooled}：
     * <pre>{@code
     * @Effect(cooldown = 300)
     * public static class Execute extends Skill<GdynNpc> {
     *     @Override protected double cooled() { return cooldownProgress(); }           // 只按攒的进度算，不按时间
     *     @Override protected void onKill(LivingEntity victim) {
     *         if (victim instanceof EnderDragon || victim.getMaxHealth() >= 100) addCooldownProgress(100);   // 只有 Boss 推进 100，3 次好
     *     }
     * }
     * }</pre>
     * 别的事件（比如治疗量、拾取）在脚本自己的回调里调 {@link #addCooldownProgress} 就行。
     */
    protected void onKill(net.minecraft.world.entity.LivingEntity victim) {}

    /** 这一轮脚本攒的进度（{@link #addCooldownProgress} 加的，不含时间）。 */
    protected final double cooldownProgress() {
        return extra;
    }

    /** 还差多少（和上限同一个单位；计时冷却就是剩余刻数）。 */
    public final int cooldownLeft() {
        return isReady() ? 0 : (int) Math.ceil(roundMax - progress());
    }

    /** 这一轮的上限（没在冷却时是现在的有效上限）。 */
    public final int cooldownTotal() {
        return (int) Math.ceil(roundStart >= 0 ? roundMax : attributes.get(SkillAttributes.COOLDOWN));
    }

    /** 是不是按时间冷却（按钮写剩余秒数）；自定义的写进度。 */
    public final boolean timedCooldown() {
        return !customCooldown;
    }

    /** 引擎用：冷却状态存进挂载实例（跨重载、读档）。 */
    public final net.minecraft.nbt.CompoundTag saveCooldown() {
        var t = new net.minecraft.nbt.CompoundTag();
        if (roundStart >= 0) {
            t.putLong("start", roundStart);
            t.putDouble("max", roundMax);
            t.putDouble("extra", extra);
            t.putInt("kills", kills);
        }
        return t;
    }

    /** 引擎用：恢复冷却状态（还有效的一轮接着算，计时的重新登记到点）。 */
    public final void loadCooldown(net.minecraft.nbt.CompoundTag t) {
        if (!t.contains("start")) {
            roundStart = -1;
            return;
        }
        roundStart = t.getLong("start");
        roundMax = t.getDouble("max");
        extra = t.getDouble("extra");
        kills = t.getInt("kills");
        if (!customCooldown && !isReady()) {
            long start = roundStart;
            scheduler.accept(start + (long) Math.ceil(roundMax), () -> {
                if (roundStart == start) {
                    isReady();
                }
            });
        }
    }

    // ---- 引擎内部 ----

    /** 供脚本引擎内部使用。 */
    public final void attachClock(java.util.function.LongSupplier clock) {
        this.clock = clock;
    }

    /** 供脚本引擎内部使用：时间轮（到某一刻做某件事）。同时看一下脚本有没有重写 {@link #cooled}。 */
    public final void attachScheduler(java.util.function.BiConsumer<Long, Runnable> scheduler) {
        this.scheduler = scheduler;
        customCooldown = false;   // 技能类（或它的父类）重写了 cooled 才用自定义冷却
        for (Class<?> c = getClass(); c != null && c != Skill.class; c = c.getSuperclass()) {
            try {
                c.getDeclaredMethod("cooled");
                customCooldown = true;
                break;
            } catch (NoSuchMethodException ignored) {
            }
        }
    }

    /**
     * 供引擎内部使用：挂载时解析声明。注解里写了的项用注解的（按类文件判断，写成和默认值一样也算写了，比如 {@code cooldown = 0}），
     * 不调用方法；没写的调用同名方法。
     * 冷却上限、射程填进技能属性的基础值。
     */
    public final void resolve(Effect e, java.util.Set<String> written) {
        attributes.setBase(SkillAttributes.COOLDOWN, Math.max(0, has(written, "cooldown") ? e.cooldown() : cooldown()));
        attributes.setBase(SkillAttributes.RANGE, Math.max(0, has(written, "range") ? e.range() : range()));
        spec.target = has(written, "target") ? e.target() : target();
        spec.walkTo = has(written, "walkTo") ? e.walkTo() : walkTo();
        spec.color = has(written, "color") ? e.color() : color();
        spec.modes = (has(written, "modes") ? e.modes() : modes()).clone();
        spec.reticle = has(written, "reticle") ? e.reticle() : reticle();
        spec.castFx = has(written, "castFx") ? e.castFx() : castFx();
        spec.interval = Math.max(0, has(written, "interval") ? e.interval() : interval());
        if (has(written, "costs")) {
            java.util.Map<String, Double> m = new java.util.LinkedHashMap<>();
            for (Cost c : e.costs()) {
                String key = !c.item().isEmpty() ? ITEM + c.item() : !c.stock().isEmpty() ? STOCK + c.stock() : c.column();
                m.put(key, Math.max(0, c.amount()));
            }
            spec.costs = java.util.Collections.unmodifiableMap(m);
        } else {
            spec.costs = java.util.Map.copyOf(costs());
        }
        spec.tags = (has(written, "tags") ? e.tags() : tags()).clone();
        spec.tagSet = PartSet.of(spec.tags);
        spec.work = has(written, "work") ? e.work() : work();
        spec.manual = has(written, "manual") ? e.manual() : manual();
        spec.interact = has(written, "interact") ? e.interact() : interact();
        spec.button = (has(written, "button") ? e.button() : button()) && !spec.interact;   // 交互在右键菜单里，不上技能栏
        spec.isDefault = has(written, "isDefault") ? e.isDefault() : isDefault();
        spec.order = has(written, "order") ? e.order() : order();
        spec.whileObeying = has(written, "whileObeying") ? e.whileObeying() : whileObeying();
    }

    private static boolean has(java.util.Set<String> written, String name) {
        return written.contains(name);
    }
}
