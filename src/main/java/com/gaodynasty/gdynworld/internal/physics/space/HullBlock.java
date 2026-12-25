package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 模型零件的表面在隐藏世界里的样子：看不见、挖不动的实心格，火把、红石、门靠它判断「后面有东西可以靠」。
 * 只在隐藏世界里自动出现，不算重量，不发给玩家当方块点。
 */
public final class HullBlock extends Block {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, GdynWorld.MOD_ID);
    private static final DeferredHolder<Block, HullBlock> HULL = BLOCKS.register("hull", () -> new HullBlock(BlockBehaviour.Properties.of()
            .strength(-1, 3600000).noLootTable().noOcclusion().sound(SoundType.METAL).pushReaction(PushReaction.BLOCK).isValidSpawn((s, l, p, t) -> false)));

    private HullBlock(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState().setValue(SHADE, false));
    }

    /** 只留影子：不画、不挡旁边方块的面，但是照样让墙角、地面暗一圈。客户端编译区段时用，不会进世界。 */
    private static final net.minecraft.world.level.block.state.properties.BooleanProperty SHADE = net.minecraft.world.level.block.state.properties.BooleanProperty.create("shade");

    public static BlockState shade() {
        return state().setValue(SHADE, true);
    }

    @Override
    protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<Block, BlockState> b) {
        b.add(SHADE);
    }

    @Override
    protected int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(SHADE) ? 15 : super.getLightBlock(state, level, pos);
    }

    public static BlockState state() {
        return HULL.get().defaultBlockState();
    }

    public static boolean is(BlockState s) {
        return s.getBlock() instanceof HullBlock;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(SHADE) ? 0.2F : 1;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }
}
