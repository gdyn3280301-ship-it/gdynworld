package com.gaodynasty.gdynworld.api.script;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * 技能的参数选择树（{@link Skill#selection}）：一个根节点，参数从子节点开始，按顺序一个个选；模式节点可以分支。
 * 选完、确认以后才提交（冷却从技能真正生效时开始，选的过程中不算）。
 * <pre>{@code
 * public SelectionSpec selection() {
 *     return SelectionSpec.root().recheckOnChange().then(Select.mode("mode")
 *         .branch("enemy", Select.units("targets").alive().enemies().healthAbove(10).exactly(5).unique())
 *         .branch("ally",  Select.units("targets").alive().allies().healthBelow(10).exactly(3).unique()));
 * }
 * }</pre>
 * 放的时候从 {@link SkillTarget#args} 取：{@code t.args().entities("targets")}、{@code t.args().is("mode", "enemy")}。
 * {@code @Effect(target = ...)} 是只有一个节点的树的简写。
 * <p>
 * <b>根节点只有一个函数</b>：接完整选区（参与者参数），一边筛一边返回 {@link Usable}。默认的 {@link #filter}：
 * 先筛掉不同阵营（OP 不算）、没有这个技能的，剩下的是分母；再筛掉冷却中、消耗不够、{@link #ownerCheck} 不过的，剩下的是分子。
 * 分母 0 不显示，分子 0 变灰（写第一个原因），其余能用。筛掉只是从参数里去掉（预览时是副本，外面感觉不到），
 * 剩下的参与者传给子节点，最后进 {@code cast}。要换就 {@link #root(Function)}，可以先调 {@link #filter} 再加自己的规则。
 */
public final class SelectionSpec {
    private final List<Select> nodes = new ArrayList<>();
    private boolean recheck;
    private ReleaseMarkers markers = ReleaseMarkers.none();
    /** 根节点的函数（null = 默认的 {@link #filter}）。 */
    private Function<Selecting<Object>, Usable> rootFn;
    private Function<Object, Usable> ownerCheck;
    /** 根节点：哪些关系的玩家能用（玩家对发动者所属方的关系，OP 算自己人）。默认自己这一方和无主的。 */
    private int viewers = Relation.mask(Relation.SELF, Relation.NONE);
    /** 注解生成的单目标节点（不同步给客户端：客户端照常单目标瞄准，服务端按它复核）。 */
    @org.jetbrains.annotations.Nullable
    private Select implicitTarget;

    private SelectionSpec() {}

    public static SelectionSpec root() {
        return new SelectionSpec();
    }

    /**
     * 自定义根节点：收到完整选区，自己筛 {@code s.casters()} 并返回 {@link Usable}。
     * <pre>{@code
     * SelectionSpec.root(s -> {                        // 至少两个人能放才行
     *     Usable u = SelectionSpec.filter(s);
     *     return u.isReady() && s.casters().size() < 2 ? Usable.disabled("fail.mymod.need_two") : u;
     * })
     * }</pre>
     */
    @SuppressWarnings("unchecked")
    public static <O> SelectionSpec root(Function<Selecting<O>, Usable> fn) {
        SelectionSpec spec = root();
        spec.rootFn = (Function<Selecting<Object>, Usable>) (Object) Objects.requireNonNull(fn);
        return spec;
    }

    public SelectionSpec then(Select node) {
        nodes.add(node);
        return this;
    }

    /** 按顺序加入多个已经配置好的节点。 */
    public SelectionSpec then(Select first, Select... following) {
        then(first);
        for (Select node : following) {
            then(node);
        }
        return this;
    }

    public SelectionSpec point(String id) {
        return then(Select.point(id));
    }

    /** 每个 ID 对应一个独立的点位参数，按给出的顺序选择。 */
    public SelectionSpec points(String first, String... following) {
        point(first);
        for (String id : following) {
            point(id);
        }
        return this;
    }

    public SelectionSpec building(String id) {
        return then(Select.building(id));
    }

    public SelectionSpec units(String id) {
        return then(Select.units(id));
    }

    public SelectionSpec value(String id) {
        return then(Select.value(id));
    }

    public SelectionSpec task(String id, String taskKind) {
        return then(Select.task(id).ofKind(taskKind));
    }

    /**
     * 根节点：哪些关系的玩家能用这个技能 / 交互（玩家对发动者所属方的关系；OP 算自己人）。默认自己这一方和无主的。
     * 比如「呼叫增援」盟友也能点：{@code viewers(Relation.SELF, Relation.ALLY, Relation.NONE)}；「招降」谁都能点：{@code viewers(Relation.values())}。
     * 更细的规则（按人数、按状态）写在自定义根节点 {@link #root(Function)} 或者 {@code cast} 里。
     */
    public SelectionSpec viewers(Relation... relations) {
        this.viewers = Relation.mask(relations);
        return this;
    }

    public boolean allowsViewer(Relation r) {
        return (viewers & (1 << r.ordinal())) != 0;
    }

    public int viewerMask() {
        return viewers;
    }

    /** 引擎用：注解生成的单目标节点。 */
    public SelectionSpec implicitTarget(@org.jetbrains.annotations.Nullable Select node) {
        this.implicitTarget = node;
        return this;
    }

    @org.jetbrains.annotations.Nullable
    public Select implicitTarget() {
        return implicitTarget;
    }

    /** 选的途中状态会变（目标血量、存活）：相关状态变了重验已选的。默认关。 */
    public SelectionSpec recheckOnChange() {
        recheck = true;
        return this;
    }

    /** 根节点对单个技能拥有者的条件，参与预览、正式释放和直接调用（{@code Effects}）的复核。 */
    @SuppressWarnings("unchecked")
    public <O> SelectionSpec ownerCheck(java.util.function.Function<O, Usable> fn) {
        this.ownerCheck = (java.util.function.Function<Object, Usable>) Objects.requireNonNull(fn);
        return this;
    }

    public Usable checkOwner(Object owner) {
        return ownerCheck == null ? Usable.ready() : ownerCheck.apply(owner);
    }

    /** 跑根节点：筛 {@code s.casters()}，返回能不能用。预览和正式提交是同一个函数。 */
    public Usable evaluateRoot(Selecting<Object> s) {
        return rootFn != null ? rootFn.apply(s) : filter(s);
    }

    /**
     * 默认的根节点函数：先筛掉不同阵营（OP 不算）、没这个技能的（剩下的是分母），再筛掉现在放不了的（剩下的是分子）。
     * 分母 0：不显示；分子 0：变灰，原因是第一个放不了的人的原因；其余能用。按钮上的「能放 / 选中」就是分子 / 分母。
     */
    public static <O> Usable filter(Selecting<O> s) {
        List<O> casters = s.casters();
        boolean isOp = s.player().hasPermissions(2);
        casters.removeIf(actor -> (!isOp && !s.sameFaction(actor)) || !s.hasSkill(actor));
        int owners = casters.size();
        if (owners == 0) {
            return Usable.hidden();
        }
        Usable refusal = null;
        boolean allHidden = true;
        int ready = 0;
        for (int i = 0; i < owners; i++) {
            O actor = casters.get(i);
            Usable admission = s.admit(actor);
            if (admission.isReady()) {
                casters.set(ready++, actor);
                continue;
            }
            if (!admission.isHidden()) {
                allHidden = false;
                if (refusal == null) {
                    refusal = admission;
                }
            }
        }
        casters.subList(ready, owners).clear();
        if (ready > 0) {
            return Usable.ready().withCounts(ready, owners);
        }
        if (allHidden) {
            return Usable.hidden();   // 都是「不该出现」的（比如 ownerCheck 隐藏）
        }
        return refusal.withCounts(0, owners);
    }

    public List<Select> nodes() {
        return nodes;
    }

    public boolean recheck() {
        return recheck;
    }

    public boolean isEmpty() {
        return nodes.isEmpty();
    }

    public CompoundTag save() {
        return save(null);
    }

    /** 同上；{@code owner} 不为空时选项节点按它展开（行为树询问发给客户端用）。 */
    /** 落点标记（选的时候地上画这招落在哪，见 {@link ReleaseMarkers}）。 */
    public SelectionSpec markers(ReleaseMarkers m) {
        this.markers = m == null ? ReleaseMarkers.none() : m;
        return this;
    }

    public ReleaseMarkers markers() {
        return markers;
    }

    public CompoundTag save(@org.jetbrains.annotations.Nullable Object owner) {
        CompoundTag t = new CompoundTag();
        if (!markers.isEmpty()) {
            t.put("markers", markers.save());
        }
        t.put("nodes", saveList(nodes, owner));
        t.putBoolean("recheck", recheck);
        t.putInt("viewers", viewers);
        return t;
    }

    public static SelectionSpec load(CompoundTag t) {
        SelectionSpec s = new SelectionSpec();
        s.nodes.addAll(loadList(t.getList("nodes", Tag.TAG_COMPOUND)));
        s.recheck = t.getBoolean("recheck");
        s.viewers = t.getInt("viewers");
        s.markers = ReleaseMarkers.load(t);
        return s;
    }

    static ListTag saveList(List<Select> list) {
        return saveList(list, null);
    }

    static ListTag saveList(List<Select> list, @org.jetbrains.annotations.Nullable Object owner) {
        ListTag l = new ListTag();
        list.forEach(n -> l.add(n.save(owner)));
        return l;
    }

    static List<Select> loadList(ListTag l) {
        List<Select> out = new ArrayList<>();
        for (int i = 0; i < l.size(); i++) {
            out.add(Select.load(l.getCompound(i)));
        }
        return out;
    }
}
