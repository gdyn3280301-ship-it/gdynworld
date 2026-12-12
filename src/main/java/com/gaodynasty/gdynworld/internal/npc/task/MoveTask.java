package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** 步行到一个点：仅仅是 {@link Moves#goTo}步骤 (阶段：路径，到达). */
public class MoveTask extends com.gaodynasty.gdynworld.internal.npc.ai.Wrap {
    private final Vec3 target;
    private final com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy;
    /** 建树时的命令修饰快照（寻路事件里给规则脚本看）。 */
    private final java.util.Set<String> modifiers;

    public MoveTask(Vec3 target) {
        this(target, com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.BRIDGE);
    }

    /** {@code policy}:它可能会改变到达那里 (一个简单的移动桥梁。Ctrl +右键也挖掘). */
    public MoveTask(Vec3 target, com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy) {
        this(target, policy, java.util.Set.of());
    }

    /**
     * {@code modifiers}：命令修饰快照，挂到移动节点上：节点每次开始寻路（包括交战后恢复）都带着它发布寻路事件，
     * 规则脚本据此决定这一次能不能挖、游、开门（比如 {@code lordera:clear}、{@code lordera:swim}）。
     */
    public MoveTask(Vec3 target, com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy, java.util.Set<String> modifiers) {
        super(Moves.goTo(target, modifiers));   // 移动子树自带稳定节点 ID（lordera:move/path 等），脚本可以包装
        this.target = target;
        this.policy = policy;
        this.modifiers = java.util.Set.copyOf(modifiers);
    }

    /** 普通移动可搭桥和跳上高处，但不会挖穿玩家的地形。 */
    @Override
    public void start(com.gaodynasty.gdynworld.internal.npc.GdynNpc npc) {
        npc.setPathPolicy(policy);   // 基础走法；寻路事件可以在移动节点开始时再改
        super.start(npc);
    }

    public Vec3 target() {
        return target;
    }

    @Override
    public String failReason() {
        return "fail.gdynworld.no_path";
    }

    @Override
    public NpcActivity activity() {
        return policy.dig ? NpcActivity.CLEARING : NpcActivity.MOVING;
    }

    @Override
    public BlockPos displayTarget() {
        return BlockPos.containing(target);
    }
}
