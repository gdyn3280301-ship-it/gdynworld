package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingOwnership;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 建筑归属变更（占领、招降、转让）：脚本只管「什么时候换给谁」，换的时候调这里。核心一次做完：换主人和阵营、请出原住户、
 * 作废原来的工地、只重染蓝图里可换色的方块、刷新领地、存档和同步。
 * <pre>{@code
 * Ownership.transfer(level, building, capturer.getOwnerUUID(), capturer.faction());   // 占领生效
 * }</pre>
 */
public final class Ownership {
    private Ownership() {}

    /** 换给新主人（null = 无主）和阵营（null = 跟主人）。返回重染了多少方块。 */
    public static int transfer(ServerLevel level, BuildingInstance building, @Nullable UUID owner, @Nullable DyeColor faction) {
        return BuildingOwnership.transfer(level, building, owner, faction);
    }

    /** 只按现在的阵营重染可换色方块（阵营改色以后用）。 */
    public static int recolor(ServerLevel level, BuildingInstance building) {
        return BuildingOwnership.recolor(level, building);
    }
}
