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
    /** 通用 4 档工作模式（轴承/扭力舵面/车轮悬挂座复用）。 */
    public static final IntegerProperty MODE = IntegerProperty.create("mode", 0, 3);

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

    // ---- 第一批：物理关节与底盘底座（物理传动轴承、舵面扭力轴承、物理伸缩活塞、悬挂车轮座、停泊锚/着陆锁） ----

    public static final DeferredBlock<Block> PHYSICS_BEARING = register("physics_bearing", () ->
            new DirectionalModeBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 6.0F).sound(SoundType.COPPER).noOcclusion(),
                    Block.box(1, 1, 1, 15, 15, 15), 1));

    public static final DeferredBlock<Block> TORSION_BEARING = register("torsion_bearing", () ->
            new DirectionalModeBlock(BlockBehaviour.Properties.of()
                    .strength(2.8F, 6.0F).sound(SoundType.COPPER).noOcclusion(),
                    Block.box(2, 2, 2, 14, 14, 14), 0));

    public static final DeferredBlock<Block> PHYSICS_PISTON = register("physics_piston", () ->
            new DirectionalExtendedBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 6.0F).sound(SoundType.METAL).noOcclusion(),
                    Block.box(1, 1, 1, 15, 15, 15)));

    public static final DeferredBlock<Block> WHEEL_MOUNT = register("wheel_mount", () ->
            new HorizontalModeBlock(BlockBehaviour.Properties.of()
                    .strength(2.8F, 6.0F).sound(SoundType.METAL).noOcclusion(),
                    Block.box(2, 0, 2, 14, 12, 14), 0));

    public static final DeferredBlock<Block> DOCKING_ANCHOR = register("docking_anchor", () ->
            new DirectionalPoweredBlock(BlockBehaviour.Properties.of()
                    .strength(3.5F, 8.0F).sound(SoundType.NETHERITE_BLOCK).noOcclusion(),
                    Block.box(1, 1, 1, 15, 15, 15)));

    // ---- 第二批：真固定翼、热气球/飞艇、潜艇与多级分离 ----

    public static final DeferredBlock<Block> AIRFOIL_WING = register("airfoil_wing", () ->
            new HorizontalModeBlock(BlockBehaviour.Properties.of()
                    .strength(1.4F, 3.5F).sound(SoundType.WOOD).noOcclusion(),
                    Block.box(0, 5, 0, 16, 11, 16), 0));

    public static final DeferredBlock<Block> BALLOON_FABRIC = register("balloon_fabric", () ->
            new Block(BlockBehaviour.Properties.of()
                    .strength(0.8F, 2.0F).sound(SoundType.WOOL)));

    public static final DeferredBlock<Block> HOT_AIR_BURNER = register("hot_air_burner", () ->
            new DirectionalPoweredBlock(BlockBehaviour.Properties.of()
                    .strength(2.8F, 6.0F).sound(SoundType.COPPER).noOcclusion(),
                    Block.box(2, 0, 2, 14, 14, 14)));

    public static final DeferredBlock<Block> BALLAST_TANK = register("ballast_tank", () ->
            new HorizontalModeBlock(BlockBehaviour.Properties.of()
                    .strength(3.2F, 7.0F).sound(SoundType.METAL).noOcclusion(),
                    Block.box(1, 0, 1, 15, 16, 15), 0));

    public static final DeferredBlock<Block> DECOUPLER_BOLT = register("decoupler_bolt", () ->
            new DirectionalPoweredBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 5.0F).sound(SoundType.METAL).noOcclusion(),
                    Block.box(2, 2, 2, 14, 14, 14)));

    public static final DeferredItem<BlockItem> AVIATION_SEAT_ITEM = item("aviation_seat", AVIATION_SEAT);
    public static final DeferredItem<BlockItem> ROTOR_HUB_ITEM = item("rotor_hub", ROTOR_HUB);
    public static final DeferredItem<BlockItem> AERO_BLADE_ITEM = item("aero_blade", AERO_BLADE);
    public static final DeferredItem<BlockItem> VECTOR_THRUSTER_ITEM = item("vector_thruster", VECTOR_THRUSTER);
    public static final DeferredItem<BlockItem> GYRO_STABILIZER_ITEM = item("gyro_stabilizer", GYRO_STABILIZER);
    public static final DeferredItem<BlockItem> TURBINE_CORE_ITEM = item("turbine_core", TURBINE_CORE);
    public static final DeferredItem<BlockItem> PHYSICS_BEARING_ITEM = item("physics_bearing", PHYSICS_BEARING);
    public static final DeferredItem<BlockItem> TORSION_BEARING_ITEM = item("torsion_bearing", TORSION_BEARING);
    public static final DeferredItem<BlockItem> PHYSICS_PISTON_ITEM = item("physics_piston", PHYSICS_PISTON);
    public static final DeferredItem<BlockItem> WHEEL_MOUNT_ITEM = item("wheel_mount", WHEEL_MOUNT);
    public static final DeferredItem<BlockItem> DOCKING_ANCHOR_ITEM = item("docking_anchor", DOCKING_ANCHOR);
    public static final DeferredItem<BlockItem> AIRFOIL_WING_ITEM = item("airfoil_wing", AIRFOIL_WING);
    public static final DeferredItem<BlockItem> BALLOON_FABRIC_ITEM = item("balloon_fabric", BALLOON_FABRIC);
    public static final DeferredItem<BlockItem> HOT_AIR_BURNER_ITEM = item("hot_air_burner", HOT_AIR_BURNER);
    public static final DeferredItem<BlockItem> BALLAST_TANK_ITEM = item("ballast_tank", BALLAST_TANK);
    public static final DeferredItem<BlockItem> DECOUPLER_BOLT_ITEM = item("decoupler_bolt", DECOUPLER_BOLT);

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

    /** 6 向朝向 + 4 档工作模式方块（物理传动轴承、舵面扭力轴承）。 */
    public static class DirectionalModeBlock extends DirectionalShapeBlock {
        private final int defaultMode;

        public DirectionalModeBlock(Properties props, VoxelShape shape, int defaultMode) {
            super(props, shape);
            this.defaultMode = defaultMode;
            registerDefaultState(defaultBlockState().setValue(MODE, defaultMode));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder);
            builder.add(MODE);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return super.getStateForPlacement(ctx).setValue(MODE, defaultMode);
        }
    }

    /** 6 向朝向 + 伸出状态方块（物理伸缩活塞）。 */
    public static class DirectionalExtendedBlock extends DirectionalShapeBlock {
        public DirectionalExtendedBlock(Properties props, VoxelShape shape) {
            super(props, shape);
            registerDefaultState(defaultBlockState().setValue(BlockStateProperties.EXTENDED, false));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder);
            builder.add(BlockStateProperties.EXTENDED);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return super.getStateForPlacement(ctx).setValue(BlockStateProperties.EXTENDED, false);
        }
    }

    /** 6 向朝向 + 锁定激活状态方块（停泊锚 / 着陆锁）。 */
    public static class DirectionalPoweredBlock extends DirectionalShapeBlock {
        public DirectionalPoweredBlock(Properties props, VoxelShape shape) {
            super(props, shape);
            registerDefaultState(defaultBlockState().setValue(BlockStateProperties.POWERED, false));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder);
            builder.add(BlockStateProperties.POWERED);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return super.getStateForPlacement(ctx).setValue(BlockStateProperties.POWERED, false);
        }
    }

    /** 4 向水平朝向 + 4 档模式方块（悬挂车轮座）。 */
    public static class HorizontalModeBlock extends HorizontalShapeBlock {
        private final int defaultMode;

        public HorizontalModeBlock(Properties props, VoxelShape shape, int defaultMode) {
            super(props, shape);
            this.defaultMode = defaultMode;
            registerDefaultState(defaultBlockState().setValue(MODE, defaultMode));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder);
            builder.add(MODE);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return super.getStateForPlacement(ctx).setValue(MODE, defaultMode);
        }
    }

    private AviationBlocks() {}
}
