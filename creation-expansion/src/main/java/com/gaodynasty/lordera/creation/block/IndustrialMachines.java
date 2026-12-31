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

    // ---- 第三批：1D 机械传动网（传动轴、大小齿轮、换向/反转齿轮箱、链式传动箱、离合器、手摇曲柄、石磨） ----

    public static final DeferredBlock<Block> KINETIC_SHAFT = register("kinetic_shaft", () ->
            new AxisKineticBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 5.0F).sound(SoundType.METAL).noOcclusion()));

    public static final DeferredBlock<Block> COGWHEEL = register("cogwheel", () ->
            new CogwheelKineticBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 5.0F).sound(SoundType.WOOD).noOcclusion(), false));

    public static final DeferredBlock<Block> LARGE_COGWHEEL = register("large_cogwheel", () ->
            new CogwheelKineticBlock(BlockBehaviour.Properties.of()
                    .strength(2.8F, 5.5F).sound(SoundType.WOOD).noOcclusion(), true));

    public static final DeferredBlock<Block> GEARBOX = register("gearbox", () ->
            new Block(BlockBehaviour.Properties.of()
                    .strength(3.0F, 6.0F).sound(SoundType.COPPER).noOcclusion()));

    public static final DeferredBlock<Block> GEARSHIFT = register("gearshift", () ->
            new AviationBlocks.DirectionalPoweredBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 6.0F).sound(SoundType.METAL).noOcclusion(),
                    Block.box(0, 0, 0, 16, 16, 16)));

    public static final DeferredBlock<Block> ENCASED_CHAIN_DRIVE = register("encased_chain_drive", () ->
            new AviationBlocks.DirectionalShapeBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 6.0F).sound(SoundType.METAL).noOcclusion(),
                    Block.box(0, 0, 0, 16, 16, 16)));

    public static final DeferredBlock<Block> KINETIC_CLUTCH = register("kinetic_clutch", () ->
            new AviationBlocks.DirectionalPoweredBlock(BlockBehaviour.Properties.of()
                    .strength(3.0F, 6.0F).sound(SoundType.METAL).noOcclusion(),
                    Block.box(1, 1, 1, 15, 15, 15)));

    public static final DeferredBlock<Block> HAND_CRANK = register("hand_crank", () ->
            new AviationBlocks.DirectionalPoweredBlock(BlockBehaviour.Properties.of()
                    .strength(1.8F, 3.5F).sound(SoundType.WOOD).noOcclusion(),
                    Block.box(3, 3, 3, 13, 13, 13)));

    public static final DeferredBlock<Block> MILLSTONE = register("millstone", () ->
            new Block(BlockBehaviour.Properties.of()
                    .strength(3.5F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.STONE).noOcclusion()));

    /** 创造模式无限马达（30 / 120 / 240 / 480 RPM 稳定高扭机械动力源，右键切档）。 */
    public static final DeferredBlock<Block> CREATIVE_MOTOR = register("creative_motor", () ->
            new AviationBlocks.DirectionalModeBlock(BlockBehaviour.Properties.of()
                    .strength(-1.0F, 3600000.0F).sound(SoundType.AMETHYST).noOcclusion()
                    .lightLevel(s -> 10),
                    Block.box(1, 1, 1, 15, 15, 15), 1));

    public static final DeferredItem<BlockItem> ALLOY_KILN_ITEM = item("alloy_kiln", ALLOY_KILN);
    public static final DeferredItem<BlockItem> WATER_WHEEL_ITEM = item("water_wheel", WATER_WHEEL);
    public static final DeferredItem<BlockItem> WIND_ROTOR_ITEM = item("wind_rotor", WIND_ROTOR);
    public static final DeferredItem<BlockItem> MECHANICAL_PRESS_ITEM = item("mechanical_press", MECHANICAL_PRESS);
    public static final DeferredItem<BlockItem> STEAM_BOILER_ITEM = item("steam_boiler", STEAM_BOILER);
    public static final DeferredItem<BlockItem> STEAM_ENGINE_ITEM = item("steam_engine", STEAM_ENGINE);
    public static final DeferredItem<BlockItem> KINETIC_SHAFT_ITEM = item("kinetic_shaft", KINETIC_SHAFT);
    public static final DeferredItem<BlockItem> COGWHEEL_ITEM = item("cogwheel", COGWHEEL);
    public static final DeferredItem<BlockItem> LARGE_COGWHEEL_ITEM = item("large_cogwheel", LARGE_COGWHEEL);
    public static final DeferredItem<BlockItem> GEARBOX_ITEM = item("gearbox", GEARBOX);
    public static final DeferredItem<BlockItem> GEARSHIFT_ITEM = item("gearshift", GEARSHIFT);
    public static final DeferredItem<BlockItem> ENCASED_CHAIN_DRIVE_ITEM = item("encased_chain_drive", ENCASED_CHAIN_DRIVE);
    public static final DeferredItem<BlockItem> KINETIC_CLUTCH_ITEM = item("kinetic_clutch", KINETIC_CLUTCH);
    public static final DeferredItem<BlockItem> HAND_CRANK_ITEM = item("hand_crank", HAND_CRANK);
    public static final DeferredItem<BlockItem> MILLSTONE_ITEM = item("millstone", MILLSTONE);
    public static final DeferredItem<BlockItem> CREATIVE_MOTOR_ITEM = item("creative_motor", CREATIVE_MOTOR);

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

    /** 按 X/Y/Z 轴向自动旋转碰撞箱的传动杆方块（彻底修复横放时碰撞箱仍竖着的问题）。 */
    public static class AxisKineticBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.FACING;
        private static final VoxelShape SHAPE_X = Block.box(0, 5, 5, 16, 11, 11);
        private static final VoxelShape SHAPE_Y = Block.box(5, 0, 5, 11, 16, 11);
        private static final VoxelShape SHAPE_Z = Block.box(5, 5, 0, 11, 11, 16);

        public AxisKineticBlock(Properties props) {
            super(props);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getClickedFace());
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return switch (state.getValue(FACING).getAxis()) {
                case X -> SHAPE_X;
                case Z -> SHAPE_Z;
                case Y -> SHAPE_Y;
            };
        }
    }

    /** Create 同款大小齿轮方块：按轴向旋转碰撞箱 + 点击已有齿轮侧面自动同轴并排啮合放置！ */
    public static class CogwheelKineticBlock extends Block {
        public static final DirectionProperty FACING = BlockStateProperties.FACING;
        private static final VoxelShape SMALL_X = Block.box(4, 1, 1, 12, 15, 15);
        private static final VoxelShape SMALL_Y = Block.box(1, 4, 1, 15, 12, 15);
        private static final VoxelShape SMALL_Z = Block.box(1, 1, 4, 15, 15, 12);
        private static final VoxelShape LARGE_X = Block.box(4, 0, 0, 12, 16, 16);
        private static final VoxelShape LARGE_Y = Block.box(0, 4, 0, 16, 12, 16);
        private static final VoxelShape LARGE_Z = Block.box(0, 0, 4, 16, 16, 12);
        private final boolean large;

        public CogwheelKineticBlock(Properties props, boolean large) {
            super(props);
            this.large = large;
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            Direction clicked = ctx.getClickedFace();
            if (ctx.getPlayer() == null || !ctx.getPlayer().isShiftKeyDown()) {
                BlockPos against = ctx.getClickedPos().relative(clicked.getOpposite());
                BlockState nb = ctx.getLevel().getBlockState(against);
                if (nb.getBlock() instanceof CogwheelKineticBlock && nb.hasProperty(FACING)) {
                    Direction nbDir = nb.getValue(FACING);
                    // 点击已有齿轮的侧面（垂直于其转轴）→ 自动继承同轴向，轻松并排啮合！
                    if (nbDir.getAxis() != clicked.getAxis()) {
                        return defaultBlockState().setValue(FACING, nbDir);
                    }
                }
            }
            return defaultBlockState().setValue(FACING, clicked);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return switch (state.getValue(FACING).getAxis()) {
                case X -> large ? LARGE_X : SMALL_X;
                case Z -> large ? LARGE_Z : SMALL_Z;
                case Y -> large ? LARGE_Y : SMALL_Y;
            };
        }
    }

    private IndustrialMachines() {}
}
