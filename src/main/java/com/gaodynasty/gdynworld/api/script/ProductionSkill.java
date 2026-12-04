package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import net.minecraft.server.level.ServerLevel;

/**
 * 生产效果：建筑的被动效果，每次触发把 {@link #production()} 这棵效用 AI 行为树推进一个间隔。
 * <pre>{@code
 * @Effect(interval = 20)            // 每 20 刻推进一次
 * public static class Forge extends ProductionSkill {
 *     @Override public Production production() { return Production.of(SWORD, AXE); }
 * }
 * }</pre>
 * {@code production()} 只在第一次用时调一次，之后用同一棵（进度存在里面）。
 */
public abstract class ProductionSkill extends Skill<BuildingInstance> {
    private Production tree;

    /** 这个效果的生产树（配方、候选）。 */
    public abstract Production production();

    /** 引擎和脚本用：同一棵树。 */
    public final Production productionTree() {
        if (tree == null) {
            tree = production();
        }
        return tree;
    }

    @Override
    public com.gaodynasty.gdynworld.internal.npc.task.NpcTask task(SkillTarget target) {
        BuildingInstance building = target.actor(BuildingInstance.class);
        if (building.level() instanceof ServerLevel level) {
            productionTree().tick(level, building, Math.max(1, intervalTicks()));
        }
        return null;
    }
}
