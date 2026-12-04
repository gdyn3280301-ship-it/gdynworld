package com.gaodynasty.gdynworld.internal.economy;

import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.Urgency;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 行为树供需节点的「黑板」：带供需元数据的节点开始时把声明登记上，结束 / 被打断时撤掉。所以登记着的就是<b>正在跑的分支</b>里的声明。
 * 调度器（{@link Market}）每轮读它：需求 = 声明的量 - 实际库存；预计产出只是计划信息（实际产出到了库存里，就自然成了供给）。
 * 节点切换分支、库存变了，下一轮自然跟着变，不用每刻扫行为树。
 */
public final class SupplyDemandBoard {
    public enum Dir { NEED, PREDICT }

    public record Decl(Dir dir, BuildingInstance owner, Res res, long amount, Urgency urgency, Set<Channel> channels) {}

    private static final Map<Object, Decl> ACTIVE = new IdentityHashMap<>();

    private SupplyDemandBoard() {}

    public static synchronized void put(Object node, Decl decl) {
        ACTIVE.put(node, decl);
    }

    public static synchronized void remove(Object node) {
        ACTIVE.remove(node);
    }

    static synchronized List<Decl> snapshot(@Nullable net.minecraft.server.level.ServerLevel level) {
        List<Decl> out = new ArrayList<>();
        for (Decl d : ACTIVE.values()) {
            if (level == null || d.owner().level() == level) {
                out.add(d);
            }
        }
        return out;
    }
}
