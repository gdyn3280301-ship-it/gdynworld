package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.exec.Behaviors;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;

/**
 * 包一棵子树的 NPC 节点（默认全部转发给子树）。带显示信息的现成动作（移动、攻击、挖掘……）继承它，只改要改的：
 * 活动类型、地图上的位置、名字、颜色、失败原因。
 */
public abstract class Wrap extends Behaviors.Decorator<GdynNpc> implements Node {
    protected Wrap(Node root) {
        super(root);
    }
}
