package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.npc.task.BuildOrder;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * 建筑归属变更的唯一入口（占领、招降、OP 改阵营、脚本转让都走这里）。一次性做完：
 * <ol>
 *   <li>换主人和阵营；</li>
 *   <li>原来的住户请出来（他们是原来那一方的），原来的施工 / 修理工地作废；</li>
 *   <li>按新阵营重染：只换蓝图里可换色的方块（羊毛、染色玻璃、混凝土……），而且只换现在确实是这个蓝图格位的方块，别的不动；</li>
 *   <li>存档、同步给客户端（领地按建筑归属算，跟着变）。</li>
 * </ol>
 * 占领的玩法（谁能占、进度、守军）在战斗附属的脚本里，这里只管「归属生效以后」。
 */
public final class BuildingOwnership {
    private BuildingOwnership() {}

    /** 换主人（{@code owner} 可为 null = 无主）和阵营（{@code faction} null = 跟主人）。返回实际重染的方块数。 */
    public static int transfer(ServerLevel level, BuildingInstance b, @Nullable UUID owner, @Nullable DyeColor faction) {
        b.setOwner(owner);
        b.setFactionOverride(faction);
        Housing.evictAll(level, b);
        for (var site : WorkSites.get(level).all()) {
            if (site instanceof BuildOrder order && b.id().equals(order.building())) {
                WorkSites.get(level).cancel(order.id());
            }
        }
        int recolored = recolor(level, b);
        b.onChange.run();
        BuildingManager.get(level).setDirty();
        com.gaodynasty.gdynworld.internal.territory.Territory.invalidateAll();   // 领地按建筑归属算
        BuildingSync.sendBuildings(level);
        return recolored;
    }

    /** 按建筑现在的阵营重染蓝图里的可换色方块（只换确实是这个格位的方块）。 */
    public static int recolor(ServerLevel level, BuildingInstance b) {
        BuildingType type = BuildingTypes.get(level.getServer()).get(b.typeId());
        var template = type != null ? Blueprints.get(level, type.structure()) : null;
        DyeColor color = b.faction(Factions.get(level.getServer()));
        if (template == null || color == null) {
            return 0;
        }
        int n = 0;
        for (Map.Entry<BlockPos, BlockState> e : BuildingPlacement.targets(template, b.origin(), b.rotation()).entrySet()) {
            BlockPos pos = e.getKey();
            if (!level.isLoaded(pos) || Dyeables.family(e.getValue().getBlock()) == null) {
                continue;   // 不是可换色的格位
            }
            BlockState current = level.getBlockState(pos);
            if (!Dyeables.matches(current, e.getValue())) {
                continue;   // 被换成了别的东西：不动
            }
            BlockState next = Dyeables.recolor(current, color);
            if (next != current) {
                level.setBlock(pos, next, Block.UPDATE_ALL);
                n++;
            }
        }
        return n;
    }
}
