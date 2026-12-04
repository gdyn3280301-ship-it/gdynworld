package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingUpgrades;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 建筑升级的入口（建筑脚本的技能、交互、规则脚本都能调）。
 * <pre>{@code
 * public List<Upgrade> upgrades(BuildingInstance b) {
 *     return List.of(Upgrade.of("forge:anvil"), Upgrade.of("forge:second_floor", "forge:anvil"));
 * }
 * public Map<BlockPos, BlockState> upgradeShape(BuildingInstance b, String id) {
 *     return id.equals("forge:second_floor") ? SECOND_FLOOR : Map.of();   // 相对基础蓝图、没旋转的坐标
 * }
 * public List<Role> roles(BuildingInstance b) {
 *     return List.of(Role.of("smith", b.hasUpgrade("forge:anvil") ? 2 : 1));   // 纯玩法升级：脚本自己读
 * }
 * // 在一个技能里：String why = Upgrades.start(level, building, "forge:anvil");
 * }</pre>
 */
public final class Upgrades {
    private Upgrades() {}

    public static List<Upgrade> available(ServerLevel level, BuildingInstance building) {
        return BuildingUpgrades.available(level, building);
    }

    /** 开始升级：不行返回原因（语言键），成了返回 null（结构升级等施工完成才算完成）。 */
    @Nullable
    public static String start(ServerLevel level, BuildingInstance building, String id) {
        return BuildingUpgrades.start(level, building, id);
    }
}
