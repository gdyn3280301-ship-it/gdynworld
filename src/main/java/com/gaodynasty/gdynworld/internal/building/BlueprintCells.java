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
 * 一个 蓝图作为空气方块的简单列表 (模板相关),由服务器和客户端共享：客户端使用它用于鬼方块和材料列表，服务器用于构建网站。放置通过相同的 原版转换 {@link Blueprints}.
 */
public final class BlueprintCells {
    /** 向客户发送的最大的蓝图。 */
    public static final int MAX_CELLS = 32768;

    public record Cell(BlockPos pos, BlockState state) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Cell> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Cell::pos,
                ByteBufCodecs.idMapper(Block.BLOCK_STATE_REGISTRY), Cell::state,
                Cell::new);
    }

    private BlueprintCells() {}

    /**
     * 跨两格方块的第二部分，例如门上半部、床头和高大植物顶部。原版 {@code setPlacedBy} 会随第一部分放置它，因此建造时无需分别放置或扣除材料。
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

    /** 世界立场和(轮换的)蓝图的原型是轮流的。 */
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
