package com.gaodynasty.gdynworld.api.script;

import org.jetbrains.annotations.Nullable;

/**
 * 拥有独立逻辑的技能。将它声明为脚本内部类并标上 {@link Effect}。每次脚本挂载创建一个技能实例，各 NPC 或建筑独立维护状态。
 * <p>
 * 重写 {@link #cast} 实现技能效果，可选重写 {@link #canCast} 和 {@link #reason} 指定施放条件和提示。
 * 可在构造器、初始化块或 {@link Effect} 注解中设置冷却、射程、消耗和间隔。冷却上限、射程是技能属性（{@link #attributes()}），注解只填基础值，
 * 外部脚本可以加来源独立的修饰。脚本可通过 {@code skill(MySkill.class)} 获取技能并调用 {@link #resetCooldown()}。
 * <p>
 * <b>冷却</b>分两个值：冷却上限（属性 {@link SkillAttributes#COOLDOWN}，一轮开始时取当时的有效值，修饰从下一轮生效）和已经冷却了多少。
 * 默认由内核计时（时间轮，每刻 +1，攒够上限就好了），不重写 {@link #cooled} 就不会调用它。要按别的东西攒（比如击杀）就重写 {@link #cooled}，
 * 返回这一轮已经冷却了多少（可以用 {@link #elapsedTicks}、{@link #killsThisRound}、{@link #addCooldownProgress} 攒的量）。
 *
 * @param <O> 技能所属对象，{@code GdynNpc} 或 {@code BuildingInstance}。
 */
public abstract class Skill<O> {
    /** 技能属性（冷却上限、射程，和脚本自己的）。 */
    private final SkillAttributes attributes = new SkillAttributes();

    public final SkillAttributes attributes() {
        return attributes;
    }
    /** 占用的身体部位（{@link BodyParts} 掩码）。 */
    private long body = BodyParts.whole();
    private boolean bodySet;

    /** 设置占用的身体部位（空 = 零资源并发）。 */
    protected final void body(BodyParts.Part... parts) {
        body = BodyParts.mask(parts);
        bodySet = true;
    }

    public final long body() {
        return body;
    }

    /** 消耗：数据列 ID → 数量。 */
    private final java.util.Map<String, Double> costs = new java.util.LinkedHashMap<>();
    private int intervalTicks;
    /** 由脚本引擎设置的游戏时间来源。 */
    private java.util.function.LongSupplier clock = () -> 0L;

    private TargetType targetType = TargetType.NONE;
    private int color;
    private String[] modes = new String[0];
    private String where = "";
    private String[] tags = new String[0];

    /** 技能类型标签（{@code @Effect(tags)}）。 */
    public final boolean hasTag(String tag) {
        return java.util.Arrays.asList(tags).contains(tag);
    }
    private String reticle = "";
    private String castFx;

    /** 瞄准时的准星（效果库 id）。 */
    public final String reticle() {
        return reticle.isEmpty() ? Fx.RETICLE_BRACKETS : reticle;
    }

    /** 在构造器里设置准星（效果库 id，覆盖注解）。 */
    protected final void reticle(String fxId) {
        this.reticle = fxId;
    }

    /** 生效时播的效果（效果库 id，空字符串 = 不播）。 */
    public final String castFx() {
        return castFx != null ? castFx : Fx.CAST;
    }

    /** 在构造器里设置生效效果（覆盖注解）。 */
    protected final void castFx(String fxId) {
        this.castFx = fxId;
    }

    /** 技能的模式 id（瞄准时 ←/→ 切换），没有就是空数组。 */
    public final String[] modes() {
        return modes;
    }

    /** 在构造器里设置模式（覆盖注解）。 */
    protected final void modes(String... ids) {
        this.modes = ids.clone();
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

    /** 自动施放的效用（越高越先放，≤ 0 不放）。默认 1。{@code @Effect(auto = true)} 的技能才会被评估。 */
    public double utility(O owner) {
        return 1.0;
    }

    /** 只决定自动任务怎么提交，身体部位由任务系统仲裁。 */
    public Autonomy.Dispatch autoDispatch(O owner, SkillTarget target) {
        return Autonomy.Dispatch.AUTO;
    }

    /** 自动施放时的目标（要选目标的技能重写；返回 null 这次不放）。无目标技能不用管。 */
    @Nullable
    public SkillTarget autoTarget(O owner) {
        return null;
    }

    /**
     * 每个执行者做的事（默认的 {@link #cast(SkillTarget)} 给每个参与者调一次）。执行者是 {@code target.actor(GdynNpc.class)}
     * （建筑技能是 {@code target.actor(BuildingInstance.class)}），其余参数都在 {@code target} 里。
     * <ul>
     *   <li>马上生效的：直接做，返回 null（这时就扣消耗、进冷却）；</li>
     *   <li>要做一会儿的（比如「去仓库卸货」）：返回任务，<b>冷却和消耗在任务成功结束时才扣</b>，被打断、失败都不扣。</li>
     * </ul>
     */
    @Nullable
    public com.gaodynasty.gdynworld.internal.npc.task.NpcTask task(SkillTarget target) {
        return null;
    }

    /**
     * 参数选择树（选什么、几个、什么条件、谁能放）。默认空。
     * 条件写在节点上（{@code Select.units("t").enemies().healthAbove(10)}），自定义条件用 {@code .where("方法名")}。
     */
    public SelectionSpec selection() {
        return SelectionSpec.root();
    }

    /**
     * 引擎用的完整选择树：{@link #selection} 写的，加上注解让系统帮你写的部分。
     * <ul>
     *   <li>{@code @Effect(target = ..., where = ...)}：树里没有节点时，生成一个隐式目标节点（客户端照常单目标瞄准，服务端按这个节点复核）。</li>
     * </ul>
     * 内核只读这棵树，不直接读注解。
     */
    public final SelectionSpec tree() {
        SelectionSpec spec = selection();
        if (spec == null) {
            spec = SelectionSpec.root();
        }
        if (spec.nodes().isEmpty() && spec.implicitTarget() == null) {
            Select node = switch (targetType) {
                case UNIT -> Select.units("target");
                case POINT -> Select.point("target");
                case BUILDING -> Select.building("target");
                default -> null;
            };
            if (node != null && !where.isEmpty()) {
                node.where(where);
            }
            spec.implicitTarget(node);
        }
        return spec;
    }

    public final TargetType targetType() {
        return targetType;
    }

    /** 射程（属性 {@link SkillAttributes#RANGE} 的有效值）。 */
    public final double range() {
        return attributes.get(SkillAttributes.RANGE);
    }

    private boolean walkTo = true;

    /** 目标在射程外时先走过去（默认）；关掉的话射程外的目标选不了（选择节点按射程筛）。 */
    public final boolean walksTo() {
        return walkTo;
    }

    protected final void walkTo(boolean walk) {
        this.walkTo = walk;
        walkToSet = true;
    }

    private boolean walkToSet;

    /** 颜色（ARGB），0 = 默认。 */
    public final int color() {
        return color;
    }

    /** 在构造器里改目标类型。 */
    protected final void target(TargetType type) {
        this.targetType = type;
    }

    /** 在构造器里设射程的基础值（覆盖注解）。 */
    protected final void range(double blocks) {
        attributes.setBase(SkillAttributes.RANGE, Math.max(0, blocks));
    }

    protected final void color(int argb) {
        this.color = argb;
    }

    private boolean interacts;

    /**
     * 交互（{@code @Effect(interact = true)}）：建筑提供、选中的 NPC 执行的技能，写法和别的技能一样（{@code Skill<GdynNpc>}，
     * 目标是这座建筑 {@code target.building()}，菜单选项是选项节点的参数）。根节点的 {@code ownerCheck} 判断的是这座建筑。
     */
    public final boolean interacts() {
        return interacts;
    }

    /** 在构造器里设冷却上限的基础值（覆盖注解）。 */
    protected final void cooldown(int ticks) {
        attributes.setBase(SkillAttributes.COOLDOWN, Math.max(0, ticks));
    }

    /** 加一项消耗（数据列 ID、数量）。 */
    protected final void cost(String column, double amount) {
        costs.put(column, Math.max(0, amount));
    }

    /** 消耗的键：{@code item:} 开头是物品，{@code stock:} 开头是建筑库存，其余是数据列。 */
    public static final String ITEM = "item:", STOCK = "stock:";

    /** 加一项物品消耗（发动者背包 / 仓储）。 */
    protected final void costItem(String itemId, int count) {
        costs.put(ITEM + itemId, (double) Math.max(0, count));
    }

    /** 加一项建筑库存消耗。 */
    protected final void costStock(String res, double amount) {
        costs.put(STOCK + res, Math.max(0, amount));
    }

    /** 将技能设为被动。满足施放条件时，每隔 {@code ticks} 个游戏刻自动触发。 */
    protected final void interval(int ticks) {
        this.intervalTicks = Math.max(0, ticks);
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

    /** 消耗（数据列 ID → 数量）。 */
    public final java.util.Map<String, Double> costs() {
        return java.util.Collections.unmodifiableMap(costs);
    }

    public final int intervalTicks() {
        return intervalTicks;
    }

    public final boolean isPassive() {
        return intervalTicks > 0;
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

    /** 供引擎内部使用。技能没有自行设置某项参数时，使用该项注解值。 */
    public final void applyDefaults(Effect effect) {
        if (!attributes.has(SkillAttributes.COOLDOWN)) {   // 注解只填基础值
            attributes.setBase(SkillAttributes.COOLDOWN, Math.max(0, effect.cooldown()));
        }
        if (!bodySet) {
            long m = 0;
            for (String id : effect.body()) {
                m |= BodyParts.register(id).bit();
            }
            body = m;
        }
        if (costs.isEmpty()) {
            for (Cost c : effect.costs()) {
                String key = !c.item().isEmpty() ? ITEM + c.item() : !c.stock().isEmpty() ? STOCK + c.stock() : c.column();
                costs.put(key, Math.max(0, c.amount()));
            }
        }
        if (intervalTicks == 0) {
            intervalTicks = Math.max(0, effect.interval());
        }
        if (targetType == TargetType.NONE) {
            targetType = effect.target();
        }
        if (where.isEmpty()) {
            where = effect.where();
        }
        if (!attributes.has(SkillAttributes.RANGE)) {
            attributes.setBase(SkillAttributes.RANGE, Math.max(0, effect.range()));
        }
        if (!walkToSet) {
            walkTo = effect.walkTo();
        }
        interacts = effect.interact();
        if (color == 0) {
            color = effect.color();
        }
        if (modes.length == 0) {
            modes = effect.modes().clone();
        }
        if (tags.length == 0) {
            tags = effect.tags().clone();
        }
        if (reticle.isEmpty()) {
            reticle = effect.reticle();
        }
        if (castFx == null) {
            castFx = effect.castFx();
        }
    }
}
