package com.gaodynasty.gdynworld.api.script;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 选择树在服务端提交时一路往下传的参数：发动者、各节点选的值、目标。每个节点拿到上一层传下来的这份，
 * 先 {@code check}（返回 {@link Usable}，不行就拒绝整次请求），再 {@code apply}（可以改：剔人、改值、换目标），再传给下一个节点。
 * 最后的结果交给技能的 {@code cast}。
 * <p>
 * 根节点最先跑，拿到的是完整选区（框选顺序，含没有这个技能的人）。{@link #admit} 是内核按最新状态给的「这个人自己能不能放」：
 * 有没有这个技能、阵营权限、冷却、消耗、距离、技能的 where 条件。
 * <pre>{@code
 * // 默认筛完后，自定义至少两人可释放才放行
 * SelectionSpec.root(s -> { Usable u = SelectionSpec.filter(s); return u.isReady() && s.casters().size() < 2 ? Usable.disabled("fail.mymod.need_two") : u; });
 *
 * // 子节点也能改：最多派 3 个离目标最近的
 * Select.point("at").apply(s -> s.keepNearest(3, s.point("at")));
 * }</pre>
 * 只有玩家提交走这条路。调度器、任务里套任务、世界脚本直接调用效果，不经过选择树（见 {@code Effects}）。
 */
public final class Selecting<O> {
    private final ServerPlayer player;
    private final List<O> selected;
    private final List<O> casters;
    private final Map<String, List<Object>> values;
    private SkillTarget target;
    private final Function<O, Usable> admit;
    private final Predicate<O> hasSkill;
    private final Predicate<O> sameFaction;
    private final Predicate<O> canCommand;
    private final Function<O, net.minecraft.world.phys.Vec3> position;
    private final boolean preview;

    public Selecting(ServerPlayer player, List<O> selected, SkillTarget target, Function<O, Usable> admit,
                     Predicate<O> hasSkill, Predicate<O> sameFaction, Predicate<O> canCommand,
                     Function<O, net.minecraft.world.phys.Vec3> position, boolean preview) {
        this.player = player;
        this.selected = Collections.unmodifiableList(new ArrayList<>(selected));
        this.casters = new ArrayList<>(selected);
        this.values = new LinkedHashMap<>();
        target.args().raw().forEach((k, v) -> values.put(k, new ArrayList<>(v)));
        this.target = target;
        this.admit = admit;
        this.hasSkill = hasSkill;
        this.sameFaction = sameFaction;
        this.canCommand = canCommand;
        this.position = position;
        this.preview = preview;
    }

    public ServerPlayer player() {
        return player;
    }

    public ServerLevel level() {
        return player.serverLevel();
    }

    /** 技能栏在选目标前运行的根节点判断。 */
    public boolean isPreview() {
        return preview;
    }

    /** 完整选区（框选顺序），只读。 */
    public List<O> selected() {
        return selected;
    }

    /** 当前的发动者名单，可以直接改（剔人、排序）。只能留选区里的人，最后内核还会独立复核权限。 */
    public List<O> casters() {
        return casters;
    }

    /** 这个人自己能不能放（有技能、阵营权限、冷却、消耗、距离、where）。没有这个技能是 hidden。 */
    public Usable admit(O candidate) {
        return admit.apply(candidate);
    }

    /** 这个人是否拥有当前技能。冷却、消耗和施放权限由 admit 判断。 */
    public boolean hasSkill(O candidate) {
        return hasSkill.test(candidate);
    }

    /** 当前玩家与候选者是否属于同一阵营。 */
    public boolean sameFaction(O candidate) {
        return sameFaction.test(candidate);
    }

    /** 完整选区里拥有当前技能的人数。 */
    public int skillOwnerCount() {
        int count = 0;
        for (O candidate : selected) {
            if (hasSkill(candidate)) {
                count++;
            }
        }
        return count;
    }

    /** 玩家能不能指挥这个人（不会技能的人借用领头者的技能时看这个）。 */
    public boolean canCommand(O candidate) {
        return canCommand.test(candidate);
    }

    /** 当前名单里可以独立施放的人数。 */
    public int admittedCount() {
        int ready = 0;
        for (O candidate : casters) {
            if (admit(candidate).isReady()) {
                ready++;
            }
        }
        return ready;
    }

    // ---- 参数 ----

    /** 一个节点选的值，可以直接改。 */
    public List<Object> values(String id) {
        return values.computeIfAbsent(id, k -> new ArrayList<>());
    }

    public void set(String id, List<?> newValues) {
        values.put(id, new ArrayList<>(newValues));
    }

    public SelectedArgs args() {
        return SelectedArgs.of(values, player);
    }

    /** 某个点节点选的位置（没有就是目标位置）。 */
    public net.minecraft.world.phys.Vec3 point(String id) {
        var p = args().point(id);
        return p != null ? p : target.currentPos();
    }

    public SkillTarget target() {
        return target;
    }

    /** 换掉目标（参数仍按 {@link #values} 走）。 */
    public void target(SkillTarget newTarget) {
        this.target = newTarget;
    }

    /** 只留离 {@code at} 最近的 {@code n} 个发动者。 */
    public void keepNearest(int n, net.minecraft.world.phys.Vec3 at) {
        casters.sort(java.util.Comparator.comparingDouble(c -> position.apply(c).distanceToSqr(at)));
        while (casters.size() > n) {
            casters.remove(casters.size() - 1);
        }
    }

    /** 引擎用：带上改过的参数的最终目标。 */
    public SkillTarget result() {
        return target.withArgs(args());
    }
}
