package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.Vec3;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * 寻路事件：一个移动节点开始（或交战后恢复、重新开始）寻路时发布，带着这个节点建树时拿到的命令修饰快照。
 * 规则脚本 / 维度脚本在 {@code onPath} 里读修饰、改这一次寻路允许的动作和代价（比如修饰 {@code lordera:clear} → 允许挖）。
 * 改的只是这一个节点这一次的寻路，不影响别的任务。
 */
public final class PathRequest {
    private final GdynNpc npc;
    private final Vec3 target;
    private final Set<String> modifiers;
    /** 允许挖开挡路的自然方块。 */
    public boolean dig;
    /** 允许垫方块搭桥、跳上高处。 */
    public boolean place = true;
    /** 允许下水游过去。 */
    public boolean swim;
    /** 允许开沿路的门（只开木门这类手能开的、并且有权用的建筑的门）。 */
    public boolean openDoors = true;
    /** 额外的寻路代价（原版 PathType → 代价，负数 = 不走）。 */
    public final Map<PathType, Float> malus = new EnumMap<>(PathType.class);

    public PathRequest(GdynNpc npc, Vec3 target, Set<String> modifiers) {
        this.npc = npc;
        this.target = target;
        this.modifiers = Set.copyOf(modifiers);
    }

    public GdynNpc npc() {
        return npc;
    }

    public Vec3 target() {
        return target;
    }

    /** 这个移动节点带的命令修饰（建树时的快照）。 */
    public Set<String> modifiers() {
        return modifiers;
    }

    public boolean has(String modifier) {
        return modifiers.contains(modifier);
    }
}
