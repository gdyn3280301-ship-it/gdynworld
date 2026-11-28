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
 * Blueprint storage and placement, entirely through vanilla structure templates: saved by the
 * vanilla template manager (world's generated/ folder; data packs can provide more), placed by
 * vanilla placement (block entities, rotation, block updates all vanilla).
 */
public final class Blueprints {
    private Blueprints() {}

    /** Captures a region (blocks only, structure voids ignored) and writes it to disk. */
    public static void save(ServerLevel level, ResourceLocation id, BlockPos min, Vec3i size, String author) {
        var manager = level.getServer().getStructureManager();
        StructureTemplate template = manager.getOrCreate(id);
        template.fillFromWorld(level, min, size, false, Blocks.STRUCTURE_VOID);
        template.setAuthor(author);
        manager.save(id);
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

    /** Places all blocks of the blueprint (vanilla placement, full block updates). */
    public static void place(ServerLevel level, StructureTemplate template, BlockPos origin, Rotation rotation) {
        template.placeInWorld(level, origin, origin, settings(rotation), level.random, Block.UPDATE_ALL);
    }

    /** Removes the blocks the blueprint consists of (only those; surrounding terrain is untouched). */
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
     * Fraction of the blueprint's non-air blocks that are present in the world (same block;
     * orientation doesn't matter). Returns -1 if part of it is in unloaded chunks.
     */
    public static float completeness(ServerLevel level, StructureTemplate template, BlockPos origin, Rotation rotation) {
        if (template.palettes.isEmpty()) {
            return 1.0F;
        }
        StructurePlaceSettings settings = settings(rotation);
        List<StructureTemplate.StructureBlockInfo> blocks = template.palettes.get(0).blocks();
        int expected = 0, present = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (StructureTemplate.StructureBlockInfo info : blocks) {
            if (info.state().isAir()) {
                continue;
            }
            BlockPos rel = StructureTemplate.calculateRelativePosition(settings, info.pos());
            cursor.setWithOffset(origin, rel);
            if (!level.isLoaded(cursor)) {
                return -1.0F;
            }
            expected++;
            if (com.gaodynasty.gdynworld.internal.building.Dyeables.matches(level.getBlockState(cursor), info.state())) {
                present++;
            }
        }
        return expected == 0 ? 1.0F : (float) present / expected;
    }
}
