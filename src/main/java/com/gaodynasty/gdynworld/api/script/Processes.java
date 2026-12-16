package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.economy.Logistics;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个来源（建筑、NPC）的全部转换：脚本的 {@code processes(...)} 往这里 {@link #add}。
 * <p>
 * 也是<b>转换图</b>的查询入口：每个维度一张，来源状态变了才重算（和调度共用同一本通知式的账），
 * 按资源能查到谁产它（{@link #producers}）、谁要它（{@link #consumers}）。HTN 规划、诊断、调度都读这张图。
 */
public final class Processes {
    /** 图里的一个节点：哪个来源（建筑或 NPC）的哪条转换。 */
    public record Node(String source, @Nullable BuildingInstance building, @Nullable GdynNpc npc, Process process) {}

    private final List<Process> list = new ArrayList<>();
    private String prefix = "";

    public Process add(String id) {
        Process p = Process.of(prefix + id);
        list.add(p);
        return p;
    }

    /** 供脚本引擎内部使用：接下来加的转换 ID 前面带上组件名（空 = 脚本自己的）。 */
    public void engineScope(String component) {
        prefix = component.isEmpty() ? "" : component + ".";
    }

    public List<Process> list() {
        return list;
    }

    /** 这个维度里能产出 {@code res} 的转换（{@code runs(0)} 的也算：能产，只是现在不想做）。 */
    public static List<Node> producers(ServerLevel level, Res res) {
        return Logistics.producers(level, res);
    }

    /** 这个维度里要吃 {@code res} 的转换。 */
    public static List<Node> consumers(ServerLevel level, Res res) {
        return Logistics.consumers(level, res);
    }

    /**
     * 整张转换图（只读，给创造附属、诊断界面看）：这个维度里所有来源的全部转换。状态没变就是缓存，不会重跑脚本。
     * 配合 {@link SupplyDemand#collect} 的需求（带 {@code cause}：急迫是从哪种产出传上来的）就能画出「谁为什么要什么」。
     */
    public static List<Node> all(ServerLevel level) {
        return Logistics.allProcesses(level);
    }

    /** 这座建筑声明的转换（最近一次收集时的）。 */
    public static List<Process> of(BuildingInstance b) {
        return Logistics.processesOf(b);
    }
}
