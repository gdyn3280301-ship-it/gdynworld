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
 * 第二批：航空与载具核心真方块（NeoForge 原生注册，零动态槽占用；物理与能源行为由热重载脚本挂载）。
 */
public final class AviationBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreationExpansion.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreationExpansion.MOD_ID);

    /** 翼片迎角档位：0=0°平翼, 1=+15°正桨/升力, 2=-15°反桨, 3=+30°大迎角。 */
    public static final IntegerProperty PITCH = IntegerProperty.create("pitch", 0, 3);

    public static final DeferredBlock<Block> AVIATION_SEAT = register("aviation_seat", () ->
            new HorizontalShapeBlock(BlockBehaviour.Properties.of()
                    .strength(1.5F, 4.0F).sound(SoundType.WOOD).noOcclusion(),
                    Block.box(1, 0, 1, 15, 10, 15)));

    public static final DeferredBlock<Block> ROTOR_HUB = register("rotor_hub", () ->
            new DirectionalShapeBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 6.0F).sound(SoundType.COPPER).noOcclusion(),
                    Block.box(2, 2, 2, 14, 14, 14)));

    public static final DeferredBlock<Block> AERO_BLADE = register("aero_blade", () ->
            new AeroBladeBlock(BlockBehaviour.Properties.of()
                    .strength(1.2F, 3.0F).sound(SoundType.WOOD).noOcclusion()));

    public static final DeferredBlock<Block> VECTOR_THRUSTER = register("vector_thruster", () ->
            new DirectionalShapeBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 6.0F).sound(SoundType.METAL).noOcclusion(),
                    Block.box(2, 2, 2, 14, 14, 14)));

    public static final DeferredBlock<Block> GYRO_STABILIZER = register("gyro_stabilizer", () ->
            new HorizontalShapeBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 5.0F).sound(SoundType.COPPER).noOcclusion(),
                    Block.box(2, 0, 2, 14, 14, 14)));

    public static final DeferredBlock<Block> TURBINE_CORE = register("turbine_core", () ->
            new HorizontalShapeBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 8.0F).sound(SoundType.NETHERITE_BLOCK).noOcclusion(),
                    Block.box(1, 0, 1, 15, 15, 15)));

    public static final DeferredItem<BlockItem> AVIATION_SEAT_ITEM = item("aviation_seat", AVIATION_SEAT);
    public static final DeferredItem<BlockItem> ROTOR_HUB_ITEM = item("rotor_hub", ROTOR_HUB);
    public static final DeferredItem<BlockItem> AERO_BLADE_ITEM = item("aero_blade", AERO_BLADE);
    public static final DeferredItem<BlockItem> VECTOR_THRUSTER_ITEM = item("vector_thruster", VECTOR_THRUSTER);
    public static final DeferredItem<BlockItem> GYRO_STABILIZER_ITEM = item("gyro_stabilizer", GYRO_STABILIZER);
    public static final DeferredItem<BlockItem> TURBINE_CORE_ITEM = item("turbine_core", TURBINE_CORE);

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

    /** 4 向水平朝向立体方块。 */
    public static class HorizontalShapeBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        private final VoxelShape shape;

        public HorizontalShapeBlock(Properties props, VoxelShape shape) {
            super(props);
            this.shape = shape;
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return shape;
        }
    }

    /** 6 向朝向立体方块（转子座、推进喷口）。 */
    public static class DirectionalShapeBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.FACING;
        private final VoxelShape shape;

        public DirectionalShapeBlock(Properties props, VoxelShape shape) {
            super(props);
            this.shape = shape;
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            // 贴面朝外放置，潜行时反向，方便 6 向拼装直升机主/尾旋翼与推进喷口
            Direction dir = ctx.getClickedFace();
            if (ctx.getPlayer() != null && ctx.getPlayer().isShiftKeyDown()) dir = dir.getOpposite();
            return defaultBlockState().setValue(FACING, dir);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return shape;
        }
    }

    /** 流线翼片 / 桨叶方块（带水平朝向 + 4 档可调迎角）。 */
    public static class AeroBladeBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        private static final VoxelShape SHAPE = Block.box(0, 6, 0, 16, 10, 16);

        public AeroBladeBlock(Properties props) {
            super(props);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PITCH, 1));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING, PITCH);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite()).setValue(PITCH, 1);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE;
        }
    }

    private AviationBlocks() {}
}
