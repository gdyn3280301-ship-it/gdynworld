package com.gaodynasty.lordera.creation.block;

import com.gaodynasty.lordera.creation.CreationExpansion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/**
 * 第二阶段（时代 I～II）：真热力冶炼与自然/蒸汽机械能核心真方块（零动态槽占用；逻辑由热重载脚本挂载）。
 */
public final class IndustrialMachines {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreationExpansion.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreationExpansion.MOD_ID);

    public static final DeferredBlock<Block> ALLOY_KILN = register("alloy_kiln", () ->
            new LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.STONE)
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 13 : 0),
                    Block.box(0, 0, 0, 16, 16, 16)));

    public static final DeferredBlock<Block> WATER_WHEEL = register("water_wheel", () ->
            new AviationBlocks.HorizontalShapeBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 5.0F).sound(SoundType.WOOD).noOcclusion(),
                    Block.box(1, 1, 1, 15, 15, 15)));

    public static final DeferredBlock<Block> WIND_ROTOR = register("wind_rotor", () ->
            new AviationBlocks.HorizontalShapeBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 5.0F).sound(SoundType.WOOD).noOcclusion(),
                    Block.box(2, 2, 2, 14, 14, 14)));

    public static final DeferredBlock<Block> MECHANICAL_PRESS = register("mechanical_press", () ->
            new AviationBlocks.HorizontalShapeBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion(),
                    Block.box(1, 0, 1, 15, 16, 15)));

    public static final DeferredBlock<Block> STEAM_BOILER = register("steam_boiler", () ->
            new LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(4.0F, 7.0F).requiresCorrectToolForDrops().sound(SoundType.COPPER).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 10 : 0),
                    Block.box(1, 0, 1, 15, 16, 15)));

    public static final DeferredBlock<Block> STEAM_ENGINE = register("steam_engine", () ->
            new AviationBlocks.HorizontalShapeBlock(BlockBehaviour.Properties.of()
                    .strength(4.0F, 7.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion(),
                    Block.box(1, 0, 1, 15, 15, 15)));

    public static final DeferredItem<BlockItem> ALLOY_KILN_ITEM = item("alloy_kiln", ALLOY_KILN);
    public static final DeferredItem<BlockItem> WATER_WHEEL_ITEM = item("water_wheel", WATER_WHEEL);
    public static final DeferredItem<BlockItem> WIND_ROTOR_ITEM = item("wind_rotor", WIND_ROTOR);
    public static final DeferredItem<BlockItem> MECHANICAL_PRESS_ITEM = item("mechanical_press", MECHANICAL_PRESS);
    public static final DeferredItem<BlockItem> STEAM_BOILER_ITEM = item("steam_boiler", STEAM_BOILER);
    public static final DeferredItem<BlockItem> STEAM_ENGINE_ITEM = item("steam_engine", STEAM_ENGINE);

    private static DeferredBlock<Block> register(String name, Supplier<Block> factory) {
        return BLOCKS.register(name, factory);
    }

    private static DeferredItem<BlockItem> item(String name, DeferredBlock<Block> block) {
        return ITEMS.registerSimpleBlockItem(name, block, new Item.Properties());
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
    }

    /** 带 LIT 燃烧状态的 4 向水平工业炉/锅炉方块。 */
    public static class LitHorizontalBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        public static final BooleanProperty LIT = BlockStateProperties.LIT;
        private final VoxelShape shape;

        public LitHorizontalBlock(Properties props, VoxelShape shape) {
            super(props);
            this.shape = shape;
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LIT, false));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING, LIT);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite()).setValue(LIT, false);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return shape;
        }
    }

    private IndustrialMachines() {}
}
