package com.gaodynasty.gdynworld.internal.building;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A blueprint as a plain list of non-air blocks (template-relative), shared by server and client:
 * the client uses it for ghost blocks and material lists, the server for build sites. Placement
 * goes through the same vanilla transform as {@link Blueprints}.
 */
public final class BlueprintCells {
    /** Biggest blueprint sent to clients. */
    public static final int MAX_CELLS = 32768;

    public record Cell(BlockPos pos, BlockState state) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Cell> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Cell::pos,
                ByteBufCodecs.idMapper(Block.BLOCK_STATE_REGISTRY), Cell::state,
                Cell::new);
    }

    private BlueprintCells() {}

    /**
     * The second half of a two-block block (upper door half, bed head, tall plant top): it comes
     * with its first half (vanilla's {@code setPlacedBy} places it), so it is never built or paid for on its own.
     */
    public static boolean isSecondary(BlockState state) {
        if (state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            return state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF)
                    == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER;
        }
        if (state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.BED_PART)) {
            return state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.BED_PART)
                    == net.minecraft.world.level.block.state.properties.BedPart.HEAD;
        }
        return false;
    }

    public static List<Cell> of(StructureTemplate template) {
        List<Cell> cells = new ArrayList<>();
        if (template.palettes.isEmpty()) {
            return cells;
        }
        for (StructureTemplate.StructureBlockInfo info : template.palettes.get(0).blocks()) {
            if (!info.state().isAir()) {
                cells.add(new Cell(info.pos(), info.state()));
                if (cells.size() >= MAX_CELLS) {
                    break;
                }
            }
        }
        return cells;
    }

    /** World positions and (rotated) states of the blueprint placed at origin with rotation. */
    public static Map<BlockPos, BlockState> placed(List<Cell> cells, BlockPos origin, Rotation rotation) {
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(rotation).setMirror(Mirror.NONE);
        Map<BlockPos, BlockState> out = new LinkedHashMap<>();
        for (Cell cell : cells) {
            out.put(origin.offset(StructureTemplate.calculateRelativePosition(settings, cell.pos())),
                    cell.state().mirror(Mirror.NONE).rotate(rotation));
        }
        return out;
    }
}
