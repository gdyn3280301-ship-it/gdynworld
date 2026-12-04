package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;

/**
 * NPC 行为的一个步骤，也就是行为树节点。节点每个游戏刻运行一小步，未结束时返回 {@link Status#RUNNING}，
 * 完成后返回 {@link Status#SUCCESS succeeded} 或 {@link Status#FAILURE failed}。复杂行为通过 {@link Nodes} 组合多个节点。
 * <p>
 * 每个节点都可以说它正在做什么 ({@link #phase()}, a 语言键);一个组合报告正在运行的孩子的阶段，因此 UI显示 e.g. "攻击 ›接近".
 */
public interface Node {
    enum Status { RUNNING, SUCCESS, FAILURE }

    /** 在第一个 tick之前调用 (并且每次重启节点时再次调用). */
    default void start(GdynNpc npc) {}

    Status tick(GdynNpc npc);

    /** 在节点完成或被打断时调用。 */
    default void stop(GdynNpc npc) {}

    /** 朗的关键正在发生的事情(最深的跑步), 或""无所作为。 */
    String phase();

    /** 没声明：沿用外层（任务）的身体部位。 */
    long INHERIT = -1L;

    /**
     * 这一刻要占的身体部位（{@link com.gaodynasty.gdynworld.api.script.BodyParts} 掩码）。组合节点报当前在跑的子节点的；
     * 走路、接近占腿，挖、放方块占手。阶段变了（比如走着走着要清路）由仲裁先放掉旧的再统一申请新的。
     */
    default long body() {
        return INHERIT;
    }
}
