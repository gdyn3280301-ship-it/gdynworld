package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import net.minecraft.server.level.ServerLevel;

/**
 * 生产效果：建筑的被动效果，每次触发把 {@link #production()} 推进一个间隔。做什么由这座建筑声明的转换决定
 * （{@code processes} 里写了 {@code ticks} 的），这里只管多久推进一次。
 * <pre>{@code
 * @Effect(interval = 20)            // 每 20 刻推进一次
 * public static class Forge extends ProductionSkill {}
 * }</pre>
 * 要加动态候选、强制选某条时重写 {@code production()}，或者在修改点 {@code lordera:production} 改。只在第一次用时调一次。
 */
public class ProductionSkill extends Skill<BuildingInstance> {
    private Production tree;

    /** 这个效果的生产（默认只做建筑声明的转换）。 */
    public Production production() {
        return Production.declared();
    }

    /** 引擎和脚本用：同一棵树。 */
    public final Production productionTree() {
        if (tree == null) {
            tree = production();
        }
        return tree;
    }

    @Override
    public com.gaodynasty.gdynworld.internal.npc.ai.Node task(SkillTarget target) {
        BuildingInstance building = target.actor(BuildingInstance.class);
        if (building.level() instanceof ServerLevel level) {
            productionTree().tick(level, building, Math.max(1, spec().interval()));
        }
        return null;
    }
}
