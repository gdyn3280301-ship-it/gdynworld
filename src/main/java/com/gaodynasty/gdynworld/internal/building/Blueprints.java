package com.gaodynasty.gdynworld.internal.building;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 蓝图存储和放置，完全通过原版结构模板：由原版模板管理器保存(世界生成/文件夹。数据包可以提供更多),通过原版放置(块实体，旋转，块更新所有原版)放置。
 */
public final class Blueprints {
    private Blueprints() {}

    /** 捕获一个区域 (只有方块，结构空白被忽略) 并将其写入磁盘中。 */
    public static void save(ServerLevel level, ResourceLocation id, BlockPos min, Vec3i size, String author) {
        var manager = level.getServer().getStructureManager();
        StructureTemplate template = manager.getOrCreate(id);
        template.fillFromWorld(level, min, size, false, Blocks.STRUCTURE_VOID);
        template.setAuthor(author);
        if (ExternalBlueprints.external(id)) {   // 外置：写到 gdynworld/blueprints/，所有存档通用
            try {
                ExternalBlueprints.write(id, template);
            } catch (java.io.IOException e) {
                org.slf4j.LoggerFactory.getLogger("lordera/blueprints").error("Could not write blueprint {}", id, e);
            }
        } else {
            manager.save(id);
        }
        reload(level.getServer(), id);   // 法杖保存：马上生效（预览、材料、完整度）
    }

    /**
     * 蓝图热更新（脚本、外部 .nbt 导入、法杖保存都走这里）：按模板 ID 从磁盘 / 数据包重新读。新的读不出来或是空的就退回上一份。
     * 成功后把蓝图格位重新发给客户端（建造预览、尺寸、材料跟着变），用这个模板的建筑都标记尽快复核完整度。返回成没成。
     */
    public static boolean reload(net.minecraft.server.MinecraftServer server, ResourceLocation id) {
        var manager = server.getStructureManager();
        if (ExternalBlueprints.external(id)) {   // 外置：从文件读，校验过才换，失败保留上一份
            if (!ExternalBlueprints.load(server, id)) {
                return false;
            }
            afterReload(server, id);
            return true;
        }
        StructureTemplate old = manager.get(id).orElse(null);
        net.minecraft.nbt.CompoundTag backup = old != null ? old.save(new net.minecraft.nbt.CompoundTag()) : null;
        manager.remove(id);
        StructureTemplate fresh = manager.get(id).orElse(null);
        boolean ok = fresh != null && fresh.getSize().getX() > 0 && fresh.getSize().getY() > 0 && fresh.getSize().getZ() > 0;
        if (!ok) {
            if (backup != null) {   // 校验失败：继续用上一份
                manager.getOrCreate(id).load(server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK), backup);
            }
            return false;
        }
        afterReload(server, id);
        return true;
    }

    private static void afterReload(net.minecraft.server.MinecraftServer server, ResourceLocation id) {
        BuildingSync.sendTypes(server);
        for (ServerLevel level : server.getAllLevels()) {
            var types = BuildingTypes.get(server);
            for (BuildingInstance b : BuildingManager.get(level).all()) {
                BuildingType type = types.get(b.typeId());
                if (type != null && type.structure().equals(id)) {
                    b.storageLayout = null;
                    BuildingManager.get(level).recheckSoon(b.id());
                }
            }
        }
    }

    @Nullable
    public static StructureTemplate get(ServerLevel level, ResourceLocation id) {
        return level.getServer().getStructureManager().get(id).orElse(null);
    }

    public static StructurePlaceSettings settings(Rotation rotation) {
        return new StructurePlaceSettings().setRotation(rotation).setMirror(Mirror.NONE).setIgnoreEntities(true);
    }

    public static BoundingBox bounds(StructureTemplate template, BlockPos origin, Rotation rotation) {
        return template.getBoundingBox(settings(rotation), origin);
    }

    /** 设置 蓝图的所有方块 (原版设置，完整方块更新). */
    public static void place(ServerLevel level, StructureTemplate template, BlockPos origin, Rotation rotation) {
        template.placeInWorld(level, origin, origin, settings(rotation), level.random, Block.UPDATE_ALL);
    }

    /** 除了蓝图所构成的方块 (只有这些方块。周围的地形未被触及). */
    public static void demolish(ServerLevel level, StructureTemplate template, BlockPos origin, Rotation rotation) {
        if (template.palettes.isEmpty()) {
            return;
        }
        StructurePlaceSettings settings = settings(rotation);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (StructureTemplate.StructureBlockInfo info : template.palettes.get(0).blocks()) {
            if (info.state().isAir()) {
                continue;
            }
            cursor.setWithOffset(origin, StructureTemplate.calculateRelativePosition(settings, info.pos()));
            if (level.isLoaded(cursor) && com.gaodynasty.gdynworld.internal.building.Dyeables.matches(level.getBlockState(cursor), info.state())) {
                level.setBlock(cursor, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    /**
     * 计算蓝图中非空气方块已在世界中放置的比例，只检查方块类型，朝向不限。部分区块未加载时返回 −1。
     */
    public static float completeness(ServerLevel level, StructureTemplate template, BlockPos origin, Rotation rotation) {
        return completeness(level, template, origin, rotation, null);
    }

    /** 格位得分：(格位, 预期, 现在) → 分数。null 用默认（算这个格位就 1，不然 0）。 */
    @FunctionalInterface
    public interface CellScore {
        double score(BlockPos pos, net.minecraft.world.level.block.state.BlockState expected, net.minecraft.world.level.block.state.BlockState current);
    }

    /**
     * 完整度：共用一个格位循环，循环里用默认匹配或者脚本的得分回调（{@code BuildingScript.matches}）。
     * 满分按预期状态当现在状态算，加权的格位满分跟着变。有没加载的格位返回 -1（这次不算）。
     */
    public static float completeness(ServerLevel level, StructureTemplate template, BlockPos origin, Rotation rotation, @Nullable CellScore scorer) {
        return completeness(level, level::isLoaded, template, origin, rotation, scorer);
    }

    /** 同上，读任意方块来源（后台复核读区块快照，{@code loaded} 看拍的时候区块在不在）。没有格位得分回调时是纯计算，可以在后台线程跑。 */
    public static float completeness(net.minecraft.world.level.BlockGetter level, java.util.function.Predicate<BlockPos> loaded,
                                     StructureTemplate template, BlockPos origin, Rotation rotation, @Nullable CellScore scorer) {
        if (template.palettes.isEmpty()) {
            return 1.0F;
        }
        StructurePlaceSettings settings = settings(rotation);
        List<StructureTemplate.StructureBlockInfo> blocks = template.palettes.get(0).blocks();
        double expected = 0, present = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (StructureTemplate.StructureBlockInfo info : blocks) {
            if (info.state().isAir()) {
                continue;
            }
            BlockPos rel = StructureTemplate.calculateRelativePosition(settings, info.pos());
            cursor.setWithOffset(origin, rel);
            if (!loaded.test(cursor)) {
                return -1.0F;
            }
            if (scorer == null) {
                expected++;
                if (com.gaodynasty.gdynworld.internal.building.Dyeables.matches(level.getBlockState(cursor), info.state())) {
                    present++;
                }
            } else {
                expected += Math.max(0, scorer.score(cursor, info.state(), info.state()));
                present += Math.max(0, scorer.score(cursor, info.state(), level.getBlockState(cursor)));
            }
        }
        return expected <= 0 ? 1.0F : (float) Math.min(1.0, present / expected);
    }
}
