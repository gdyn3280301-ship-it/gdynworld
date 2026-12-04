package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 技能的全部参数：选择树一步步筛完以后剩下的东西都在这里，技能只认它。
 * <ul>
 *   <li>{@link #participants}：参与者（框选的发动者，根节点筛掉不同阵营、没这技能、不满足条件的以后剩下的）；</li>
 *   <li>{@link #args}：被选参数（各个节点选的单位、建筑、点、选项……），{@link #entity} / {@link #building} / {@link #chunk} 是主目标的快捷方式；</li>
 *   <li>{@link #actor}：每个人执行时（{@code Skill.task}）是这一个执行者，整批 {@code cast} 时是 null。</li>
 * </ul>
 * {@link #pos} 一定有：地点就是那个点，单位是它的位置，建筑是入口，区块是中心。
 */
public record SkillTarget(TargetType type, Vec3 pos, @Nullable LivingEntity entity, @Nullable BuildingInstance building,
                          @Nullable ChunkPos chunk, String mode, SelectedArgs args, @Nullable Casters<?> participants, @Nullable Object actor) {
    public SkillTarget(TargetType type, Vec3 pos, @Nullable LivingEntity entity, @Nullable BuildingInstance building,
                       @Nullable ChunkPos chunk, String mode, SelectedArgs args, @Nullable Casters<?> participants) {
        this(type, pos, entity, building, chunk, mode, args, participants, null);
    }

    public SkillTarget(TargetType type, Vec3 pos, @Nullable LivingEntity entity, @Nullable BuildingInstance building,
                       @Nullable ChunkPos chunk, String mode, SelectedArgs args) {
        this(type, pos, entity, building, chunk, mode, args, null, null);
    }

    /** 这一个执行者（{@code Skill.task} 里用）：NPC 技能是那个 NPC，建筑技能是那座建筑。 */
    public <T> T actor(Class<T> type) {
        if (!type.isInstance(actor)) {
            throw new IllegalStateException("This skill target has no " + type.getSimpleName() + " actor");
        }
        return type.cast(actor);
    }

    /** 引擎用：给每个执行者一份带上自己的参数。 */
    public SkillTarget withActor(@Nullable Object who) {
        return who == actor ? this : new SkillTarget(type, pos, entity, building, chunk, mode, args, participants, who);
    }

    public SkillTarget(TargetType type, Vec3 pos, @Nullable LivingEntity entity, @Nullable BuildingInstance building, @Nullable ChunkPos chunk) {
        this(type, pos, entity, building, chunk, "", SelectedArgs.EMPTY);
    }

    public SkillTarget(TargetType type, Vec3 pos, @Nullable LivingEntity entity, @Nullable BuildingInstance building,
                       @Nullable ChunkPos chunk, String mode) {
        this(type, pos, entity, building, chunk, mode, SelectedArgs.EMPTY);
    }

    /** 选择树的节点参数，以及由服务端填入的发令玩家。 */
    public SelectedArgs args() {
        return args;
    }

    /** 玩家瞄准时用 ←/→ 选的模式（{@link Effect#modes} 里的一个 id）；技能没有模式时是空字符串。 */
    public String mode() {
        return mode;
    }

    /** 是不是这个模式。 */
    public boolean isMode(String id) {
        return mode.equals(id);
    }

    public SkillTarget withMode(String id) {
        return new SkillTarget(type, pos, entity, building, chunk, id, args, participants, actor);
    }

    /** 整批施法所用的参与者与派发操作。 */
    public <O> Casters<O> participants(Class<O> ownerType) {
        if (participants == null) {
            throw new IllegalStateException("No participants on this skill target");
        }
        return participants.forType(ownerType);
    }

    /** 只换位置（每个发动者在自己脚下放），参数、模式、参与者都留着。 */
    public SkillTarget atPos(Vec3 newPos) {
        return new SkillTarget(type, newPos, entity, building, chunk, mode, args, participants, actor);
    }

    public SkillTarget withArgs(SelectedArgs newArgs) {
        return new SkillTarget(type, pos, entity, building, chunk, mode, newArgs, participants, actor);
    }

    public SkillTarget withParticipants(@Nullable Casters<?> group) {
        return group == participants ? this : new SkillTarget(type, pos, entity, building, chunk, mode, args, group, actor);
    }

    /** 无目标技能用的。 */
    public static SkillTarget none(Vec3 at) {
        return new SkillTarget(TargetType.NONE, at, null, null, null);
    }

    public boolean hasEntity() {
        return entity != null;
    }

    public boolean hasBuilding() {
        return building != null;
    }

    /** 单位目标现在的位置（会动）；其他目标就是 {@link #pos}。 */
    public Vec3 currentPos() {
        return entity != null ? entity.position() : pos;
    }

    /** 目标还在不在（单位死了 / 建筑没了就不在了）。 */
    public boolean valid() {
        if (type == TargetType.UNIT) {
            return entity != null && entity.isAlive() && !entity.isRemoved();
        }
        if (type == TargetType.BUILDING) {
            return building != null && building.level() != null
                    && com.gaodynasty.gdynworld.internal.building.BuildingManager.get(building.level()).get(building.id()) != null;
        }
        return true;
    }
}
