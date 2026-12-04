package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * NPC正在完成的单位工作。玩家指令和(后来)从建筑物中声称的工作都是任务，因此NPC有一个单一的执行路径。任务对建筑物一无所知。
 * <p>
 * 仅限服务器侧。
 */
public interface NpcTask {
    /** 当NPC承担此任务时调用一次。 */
    default void start(GdynNpc npc) {}

    /** 当当前任务完成时，调用每个 游戏刻。 返回 true。 */
    boolean tick(GdynNpc npc);

    /** 在任务完成，更换或取消时调用。 */
    default void stop(GdynNpc npc) {}

    /** 根据 NPC所示的行为。 */
    NpcActivity activity();

    /** 返回当前任务所属的共享工地，取消工地时可以一并停止任务。 */
    @Nullable
    default WorkSite workSite() {
        return null;
    }

    /** 当前步骤的语言键，界面显示为「活动 › 阶段」。没有阶段时为空字符串。 */
    default String phase() {
        return "";
    }

    /** 对于任务而言，NPC是自主 (反射);任何指令都取代它们，它们从来没有排队。 */
    default boolean automatic() {
        return false;
    }

    /** 在任务的方向上，向玩家展示为路径点线。如果没有位置，则是零。 */
    @Nullable
    default BlockPos displayTarget() {
        return null;
    }

    /**
     * 永远不会自己结束的任务（原地待命、巡逻）。排在它后面的命令会直接顶替它，不会永远等下去。
     */
    default boolean endless() {
        return false;
    }

    /** 结束时是不是成功完成了（被打断、走不到、条件不满足都算失败）。技能的冷却只在成功时开始。 */
    default boolean succeeded() {
        return true;
    }

    /** 失败的原因（语言键），没有就是 null。任务结束时会告诉玩家。 */
    @Nullable
    default String failReason() {
        return null;
    }

    /**
     * 名字的语言键（技能、交互的名字）。排队的路线上每一步的编号牌后面写这个名字的第一个字，好分清几个技能谁先谁后。
     * 空串就只写编号（移动、攻击这种看颜色就知道）。
     */
    default String label() {
        return "";
    }

    /**
     * 要占用的身体部位（{@link com.gaodynasty.gdynworld.api.script.BodyParts} 的掩码）。主任务默认全身；
     * 并发的事（瞬发技能、法阵、边走边喝药）声明得小一些，就能和主任务同时做。
     */
    default long body() {
        return com.gaodynasty.gdynworld.api.script.BodyParts.whole();
    }

    /**
     * 还没开始时预计要的身体部位（Shift 排队按部位判断用：和前面的不冲突就马上并发做）。默认就是 {@link #body}。
     */
    default long plannedBody(GdynNpc npc) {
        return body();
    }

    /** 还没开始就被清出队列（队列被替换、删掉最后一步）时调用。 */
    default void dropped(GdynNpc npc) {}

    /** 被更急的事抢走身体部位、暂停过，现在拿回来了：恢复原动作或重算路径（导航在暂停时已经交出去了）。 */
    default void resumed(GdynNpc npc) {}

    /** 路径点和路线的颜色（ARGB），0 表示按活动类型的默认颜色。 */
    default int color() {
        return 0;
    }
}
