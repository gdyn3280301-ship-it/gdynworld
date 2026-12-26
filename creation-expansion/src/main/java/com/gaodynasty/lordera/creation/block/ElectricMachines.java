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
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/**
 * 第三阶段（时代 III）：电气化与真直流电网核心真方块（零动态槽，接入 {@code core.electric.ElectricGrid} 与 {@code creation.energy}）。
 */
public final class ElectricMachines {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreationExpansion.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreationExpansion.MOD_ID);

    /** 蓄电池输出档（0=0V, 1=12V, 2=24V, 3=48V）或变压器变比档（0=1:4, 1=1:10, 2=4:1, 3=10:1）。 */
    public static final IntegerProperty MODE = IntegerProperty.create("mode", 0, 3);
    public static final BooleanProperty BLOWN = BooleanProperty.create("blown");

    public static final DeferredBlock<Block> DYNAMO = register("dynamo", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.COPPER).noOcclusion(),
                    Block.box(1, 0, 1, 15, 15, 15)));

    public static final DeferredBlock<Block> ELECTRIC_MOTOR = register("electric_motor", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion(),
                    Block.box(1, 0, 1, 15, 15, 15)));

    public static final DeferredBlock<Block> INSULATED_CABLE = register("insulated_cable", () ->
            new Block(BlockBehaviour.Properties.of()
                    .strength(1.5F, 3.0F).sound(SoundType.COPPER).noOcclusion()) {
                private final VoxelShape shape = Block.box(4, 4, 4, 12, 12, 12);
                @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return shape; }
            });

    public static final DeferredBlock<Block> BATTERY_BOX = register("battery_box", () ->
            new ModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion(),
                    Block.box(1, 0, 1, 15, 15, 15), 2));

    public static final DeferredBlock<Block> KNIFE_SWITCH = register("knife_switch", () ->
            new SwitchBlock(BlockBehaviour.Properties.of()
                    .strength(2.0F, 4.0F).sound(SoundType.STONE).noOcclusion()));

    public static final DeferredBlock<Block> FUSE_BOX = register("fuse_box", () ->
            new FuseBlock(BlockBehaviour.Properties.of()
                    .strength(2.0F, 4.0F).sound(SoundType.GLASS).noOcclusion()));

    public static final DeferredBlock<Block> TRANSFORMER = register("transformer", () ->
            new ModeHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(4.0F, 7.0F).requiresCorrectToolForDrops().sound(SoundType.COPPER).noOcclusion(),
                    Block.box(1, 0, 1, 15, 16, 15), 0));

    public static final DeferredBlock<Block> INDUSTRIAL_LAMP = register("industrial_lamp", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(2.0F, 4.0F).sound(SoundType.GLASS).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 15 : 0),
                    Block.box(2, 0, 2, 14, 14, 14)));

    public static final DeferredBlock<Block> ELECTRIC_FURNACE = register("electric_furnace", () ->
            new IndustrialMachines.LitHorizontalBlock(BlockBehaviour.Properties.of()
                    .strength(4.0F, 8.0F).requiresCorrectToolForDrops().sound(SoundType.NETHERITE_BLOCK).noOcclusion()
                    .lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 14 : 0),
                    Block.box(0, 0, 0, 16, 16, 16)));

    public static final DeferredItem<BlockItem> DYNAMO_ITEM = item("dynamo", DYNAMO);
    public static final DeferredItem<BlockItem> ELECTRIC_MOTOR_ITEM = item("electric_motor", ELECTRIC_MOTOR);
    public static final DeferredItem<BlockItem> INSULATED_CABLE_ITEM = item("insulated_cable", INSULATED_CABLE);
    public static final DeferredItem<BlockItem> BATTERY_BOX_ITEM = item("battery_box", BATTERY_BOX);
    public static final DeferredItem<BlockItem> KNIFE_SWITCH_ITEM = item("knife_switch", KNIFE_SWITCH);
    public static final DeferredItem<BlockItem> FUSE_BOX_ITEM = item("fuse_box", FUSE_BOX);
    public static final DeferredItem<BlockItem> TRANSFORMER_ITEM = item("transformer", TRANSFORMER);
    public static final DeferredItem<BlockItem> INDUSTRIAL_LAMP_ITEM = item("industrial_lamp", INDUSTRIAL_LAMP);
    public static final DeferredItem<BlockItem> ELECTRIC_FURNACE_ITEM = item("electric_furnace", ELECTRIC_FURNACE);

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

    public static class ModeHorizontalBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        private final VoxelShape shape;

        public ModeHorizontalBlock(Properties props, VoxelShape shape, int defaultMode) {
            super(props);
            this.shape = shape;
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(MODE, defaultMode));
        }

        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, MODE); }
        @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
        }
        @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return shape; }
    }

    public static class SwitchBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
        private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 10, 14);

        public SwitchBlock(Properties props) {
            super(props);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWERED, true));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, POWERED); }
        @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite()).setValue(POWERED, true);
        }
        @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return SHAPE; }
    }

    public static class FuseBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 12, 14);

        public FuseBlock(Properties props) {
            super(props);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(BLOWN, false));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, BLOWN); }
        @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite()).setValue(BLOWN, false);
        }
        @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return SHAPE; }
    }

    private ElectricMachines() {}
}
