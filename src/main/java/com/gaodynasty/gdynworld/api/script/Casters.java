package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * 一次提交的整批发动者（通过 {@link SkillTarget#participants(Class)} 取得），保留选择树根节点筛出的框选顺序。
 * <p>
 * 怎么派由技能决定：
 * <ul>
 *   <li>{@link #together()}：整批一个分组（默认就是这样）；</li>
 *   <li>{@link #together(List)} / {@link #together(List, SkillTarget)}：一组人一个分组，分几次调就分几组；</li>
 *   <li>{@link #findGroup} + {@link #join}：加入已有的分组（比如已经在挖的工地）；{@link #newGroup}：自己定义每人跑的子树。</li>
 * </ul>
 * 列表是空的（根节点筛完没人）时什么都别做：不建分组、不扣消耗、不进冷却。
 * 消耗和冷却在每个人真正放出来时从他自己那份技能扣；根节点放进来的、自己没有这个技能的人不扣。
 *
 * @param <O> 发动者类型，{@code GdynNpc} 或 {@code BuildingInstance}。
 */
public abstract class Casters<O> {
    private final Class<O> ownerType;
    protected final List<O> actors;
    protected final SkillTarget target;
    protected final Command command;

    protected Casters(Class<O> ownerType, List<O> actors, SkillTarget target, Command command) {
        this.ownerType = ownerType;
        this.actors = List.copyOf(actors);
        this.target = target;
        this.command = command;
    }

    @SuppressWarnings("unchecked")
    final <T> Casters<T> forType(Class<T> type) {
        if (!ownerType.equals(type)) {
            throw new IllegalArgumentException("Expected participants of type " + ownerType.getName());
        }
        return (Casters<T>) this;
    }

    /** 全部发动者（框选顺序）。 */
    public final List<O> all() {
        return actors;
    }

    public final boolean isEmpty() {
        return actors.isEmpty();
    }

    public final int size() {
        return actors.size();
    }

    @Nullable
    public final O first() {
        return actors.isEmpty() ? null : actors.get(0);
    }

    /** 离某个点最近的发动者。 */
    @Nullable
    public final O nearest(Vec3 at) {
        return actors.stream().min(Comparator.comparingDouble(a -> position(a).distanceToSqr(at))).orElse(null);
    }

    /** 这次选好的参数。 */
    public final SkillTarget target() {
        return target;
    }

    /** 这次命令（发令来源、入队方式、修饰、批次）。 */
    public final Command command() {
        return command;
    }

    /** 这个人自己有没有这个技能（根节点可以把没有的人也放进来）。 */
    public abstract boolean hasSkill(O actor);

    /** 发动者的位置。 */
    public abstract Vec3 position(O actor);

    /** 整批一个分组（默认）：每人的执行器里加一个分支，分支加入同一个分组。 */
    public final void together() {
        together(actors, target);
    }

    public final void together(List<O> group) {
        together(group, target);
    }

    /** 这一组人一个分组，每人走到施法距离内各自放；建筑发动的当场放。 */
    public abstract void together(List<O> group, SkillTarget target);

    /** 查一个还有效的分组（种类 + 身份参数），没有返回 null。 */
    @Nullable
    public abstract UUID findGroup(String kind, Object identity);

    /** 新建一个分组：每个参与者跑的子树由 {@code member} 给。返回分组 ID（还没有人，之后 {@link #join}）。 */
    public abstract UUID newGroup(String kind, Object identity, Function<GdynNpc, Node> member);

    /** 让这组人按这次命令的入队方式加入一个分组（分组还有效、资格、容量在轮到时再查）。 */
    public abstract void join(UUID groupId, List<O> group);

    /** 同上。 */
    public final void join(com.gaodynasty.gdynworld.internal.exec.Group g, List<O> group) {
        join(g.id, group);
    }

    /** 按 ID 取一个还有效的分组。 */
    @Nullable
    public abstract com.gaodynasty.gdynworld.internal.exec.Group group(UUID id);

    /** 查这一类、满足条件的还有效的分组（比如「包含这个方块的挖掘工地」）。 */
    public abstract <T extends com.gaodynasty.gdynworld.internal.exec.Group> List<T> groups(Class<T> type, java.util.function.Predicate<T> filter);

    /** 新建并登记一个分组（继承 Group 的类，或 {@code Groups.move(...)} 这类常用的）。 */
    public abstract <T extends com.gaodynasty.gdynworld.internal.exec.Group> T create(Function<net.minecraft.server.level.ServerLevel, T> factory);

    /** 登记一个自己 new 出来的分组（工地）。 */
    public abstract <T extends com.gaodynasty.gdynworld.internal.exec.Group> T add(T group);

    /** 发动的维度。 */
    public abstract net.minecraft.server.level.ServerLevel level();

    /** 下令的玩家（自动发动的是 null）。 */
    @Nullable
    public abstract net.minecraft.server.level.ServerPlayer player();

    /** 告诉下令的玩家为什么不行（语言键）。 */
    public final void fail(String key, Object... args) {
        if (player() != null) {
            com.gaodynasty.gdynworld.internal.network.FailPayload.toPlayer(player(), key, args);
        }
    }
}
