package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 在 {@link WorkSites} 登记的共享工地，用于挖掘或放置指定方块。任意数量的 NPC 都可加入，玩家可以查看或取消。任务完成或最后一名工人离开时，工地结束。
 */
public interface WorkSite {
    enum Kind { DIG, BUILD }

    UUID id();

    Kind kind();

    /** 仍有待处理的块 (可显示). */
    List<BlockPos> remaining();

    /** 加入这个网站时，一个 NPC得到的任务。 */
    com.gaodynasty.gdynworld.internal.npc.ai.Node newTask();

    boolean isFinished();

    Set<Integer> workerIds();

    void join(GdynNpc npc);

    void leave(GdynNpc npc);
}
