package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Upgrade;
import com.gaodynasty.gdynworld.internal.npc.task.BuildOrder;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 建筑升级：按稳定 ID 存已完成的升级，依赖先查。
 * <ul>
 *   <li>纯玩法升级（脚本没给形状）：马上完成，脚本读 {@code building.hasUpgrade(id)} 改职位容量、技能、配方；</li>
 *   <li>结构升级：脚本的 {@code upgradeShape} 给相对基础蓝图的格位变化，这里旋转到世界坐标、查占地和冲突，只把差量做成工地，
 *       工地完成时算完成。</li>
 * </ul>
 * 建筑身份、库存、住户都不变；修复按已完成的升级合成结构（{@link #shape}）。
 */
public final class BuildingUpgrades {
    private BuildingUpgrades() {}

    /** 这座建筑能做的升级（挂着的建筑脚本取并集）。 */
    public static List<Upgrade> available(ServerLevel level, BuildingInstance b) {
        Map<String, Upgrade> out = new LinkedHashMap<>();
        for (BuildingScript s : com.gaodynasty.gdynworld.internal.script.ScriptRuntime.buildingScripts(level, b)) {
            try {
                s.upgrades(b).forEach(u -> out.putIfAbsent(u.id(), u));
            } catch (Throwable ignored) {
            }
        }
        return List.copyOf(out.values());
    }

    /** 开始一个升级。不行返回原因（语言键），成了返回 null。 */
    @Nullable
    public static String start(ServerLevel level, BuildingInstance b, String id) {
        Upgrade up = available(level, b).stream().filter(u -> u.id().equals(id)).findFirst().orElse(null);
        if (up == null) {
            return "fail.gdynworld.upgrade_unknown";
        }
        if (b.hasUpgrade(id)) {
            return "fail.gdynworld.upgrade_done";
        }
        if (b.pendingUpgrade() != null) {
            return "fail.gdynworld.upgrade_busy";
        }
        for (String need : up.requires()) {
            if (!b.hasUpgrade(need)) {
                return "fail.gdynworld.upgrade_requires";
            }
        }
        Map<BlockPos, BlockState> delta = worldShape(level, b, id);
        if (delta == null) {
            return "fail.gdynworld.upgrade_shape";   // 形状回调出错：不开始
        }
        // 占地和冲突：差量格位不能压到别的建筑上
        for (BuildingInstance other : BuildingManager.get(level).all()) {
            if (other != b) {
                for (BlockPos p : delta.keySet()) {
                    if (other.bounds().isInside(p)) {
                        return "message.gdynworld.building_overlap";
                    }
                }
            }
        }
        Map<BlockPos, BlockState> todo = new LinkedHashMap<>();
        delta.forEach((pos, state) -> {
            if (!Dyeables.matches(level.getBlockState(pos), state)) {
                todo.put(pos, state);
            }
        });
        if (todo.isEmpty()) {
            b.completeUpgrade(id);   // 纯玩法升级，或者形状已经在了：马上生效
            changed(level, b);
            return null;
        }
        b.pendingUpgrade = id;
        WorkSites.get(level).add(new BuildOrder(level, todo, b.id()));
        changed(level, b);
        return null;
    }

    /** 施工中的结构升级：这座建筑没有在跑的工地了就看形状齐没齐（建筑管理器复核时调）。 */
    static void check(ServerLevel level, BuildingInstance b) {
        String id = b.pendingUpgrade();
        if (id == null) {
            return;
        }
        boolean building = WorkSites.get(level).all().stream()
                .anyMatch(s -> s instanceof BuildOrder o && b.id().equals(o.building()) && !s.isFinished());
        if (building) {
            return;
        }
        Map<BlockPos, BlockState> shape = worldShape(level, b, id);
        if (shape == null) {
            // 形状算不出来：保留待处理，报原因，等脚本修好再复核
            org.slf4j.LoggerFactory.getLogger(BuildingUpgrades.class).warn("Upgrade {} of building {}: shape callback failed, kept pending", id, b.id());
            return;
        }
        for (BlockPos p : shape.keySet()) {
            if (!level.isLoaded(p)) {
                return;   // 有格位没加载：延后判定，加载了再看（不能当成已经建好）
            }
        }
        boolean done = shape.entrySet().stream().allMatch(e -> Dyeables.matches(level.getBlockState(e.getKey()), e.getValue()));
        if (done) {
            b.completeUpgrade(id);
        } else {
            b.pendingUpgrade = null;   // 工地没了但没建完（取消了）：不算完成，可以重新开始
        }
        changed(level, b);
    }

    /** 一个升级的形状，旋转到世界坐标。哪个脚本的形状回调出错就返回 null（不能只算一部分）。 */
    @Nullable
    public static Map<BlockPos, BlockState> worldShape(ServerLevel level, BuildingInstance b, String id) {
        Map<BlockPos, BlockState> out = new LinkedHashMap<>();
        var settings = Blueprints.settings(b.rotation());
        for (BuildingScript s : com.gaodynasty.gdynworld.internal.script.ScriptRuntime.buildingScripts(level, b)) {
            Map<BlockPos, BlockState> rel;
            try {
                rel = s.upgradeShape(b, id);
            } catch (Throwable t) {
                org.slf4j.LoggerFactory.getLogger(BuildingUpgrades.class).warn("Upgrade shape callback failed for {}", id, t);
                return null;
            }
            rel.forEach((pos, state) -> out.put(b.origin().offset(StructureTemplate.calculateRelativePosition(settings, pos)),
                    state.rotate(level, b.origin(), b.rotation())));
        }
        return out;
    }

    /** 修复用的完整结构：基础蓝图格位，再按完成顺序叠上已完成升级的形状。 */
    public static Map<BlockPos, BlockState> shape(ServerLevel level, BuildingInstance b, Map<BlockPos, BlockState> base) {
        Map<BlockPos, BlockState> out = new LinkedHashMap<>(base);
        for (String id : b.upgrades()) {
            Map<BlockPos, BlockState> up = worldShape(level, b, id);
            if (up != null) {
                out.putAll(up);
            }
        }
        return out;
    }

    private static void changed(ServerLevel level, BuildingInstance b) {
        BuildingManager.get(level).setDirty();
        BuildingSync.sendBuildings(level);
    }
}
