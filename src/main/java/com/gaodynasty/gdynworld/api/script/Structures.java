package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

/**
 * 包里的野外结构（{@code packs/<包>/structures/*.json}）的事件。结构走原版世界生成（间距、群系、{@code /locate}、地形适配），
 * 放下后登记成建筑；驻守在有玩家第一次靠近时按模板刷一次，之后补不补人、换不换防由脚本决定。
 */
public final class Structures {
    /** 结构里的建筑登记好了（还没有驻守）。 */
    public record Generated(ServerLevel level, BuildingInstance building, String rule) {}

    /** 第一次刷驻守之后（{@code garrison} 是这次刷出来的，可能是空的）。 */
    public record Garrisoned(ServerLevel level, BuildingInstance building, String rule, List<GdynNpc> garrison) {}

    public static final Signal<Generated> onGenerated = new Signal<>("lordera:structure/generated");
    public static final Signal<Garrisoned> onGarrisoned = new Signal<>("lordera:structure/garrisoned");

    /** 驻守 NPC 的标签：{@code lordera:garrison/<建筑 UUID>}。 */
    public static String garrisonTag(BuildingInstance building) {
        return "lordera:garrison/" + building.id();
    }

    private Structures() {}
}
