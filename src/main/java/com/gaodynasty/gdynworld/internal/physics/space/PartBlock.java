package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.internal.physics.backend.Surfaces;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.BlockHitResult;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.jetbrains.annotations.Nullable;

/**
 * 原版眼里的一个模型零件（{@link PartCell}）。挖多快、要什么工具、什么声音，都转问脚本指定的那种方块；
 * 没指定的零件和基岩一样挖不动。
 */
public final class PartBlock extends Block {
    private static final DeferredHolder<Block, PartBlock> PART = HullBlock.BLOCKS.register("part", () -> new PartBlock(BlockBehaviour.Properties.of()
            .strength(-1, 3600000).noLootTable().noOcclusion().sound(SoundType.METAL).pushReaction(PushReaction.BLOCK)));

    private PartBlock(Properties p) {
        super(p);
    }

    /** 让类加载，登记才会发生。 */
    public static void init() {}

    public static BlockState state() {
        return PART.get().defaultBlockState();
    }

    public static Block block() {
        return PART.get();
    }

    static @Nullable PartCell cell(BlockGetter level, BlockPos at) {
        return level instanceof Level l && FarZone.ship(l, at) instanceof PartCell c ? c : null;
    }

    /** 挖起来像什么，挖不动是 null。 */
    private static @Nullable BlockState like(BlockGetter level, BlockPos at) {
        PartCell c = cell(level, at);
        return c == null || c.dig() == null ? null : c.dig().like();
    }

    /** 声音、碎屑像什么，说不上来是 null。 */
    public static @Nullable BlockState made(BlockGetter level, BlockPos at) {
        PartCell c = cell(level, at);
        return c == null ? null : c.made();
    }

    @Override protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos at) {
        BlockState like = like(level, at);
        return like == null ? 0 : like.getDestroyProgress(player, level, at);
    }

    @Override public boolean canHarvestBlock(BlockState state, BlockGetter level, BlockPos at, Player player) {
        BlockState like = like(level, at);
        return like != null && like.canHarvestBlock(level, at, player);
    }

    @Override public SoundType getSoundType(BlockState state, LevelReader level, BlockPos at, @Nullable Entity entity) {
        BlockState like = made(level, at);
        return like == null ? super.getSoundType(state, level, at, entity) : like.getSoundType(level, at, entity);
    }

    @Override public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos at, Player player) {
        PartCell c = cell(level, at);
        return c == null || c.dig() == null ? ItemStack.EMPTY : c.dig().item().copy();
    }

    /** 原版的左键：开始挖、敲一下都从这里来。 */
    @Override protected void attack(BlockState state, Level level, BlockPos at, Player player) {
        if (player instanceof ServerPlayer p && cell(level, at) instanceof PartCells.Cell c) c.body.punch(p, c.index);
    }

    /** 原版的右键，潜行拿着东西时原版不会问到这里。 */
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos at, Player player, BlockHitResult hit) {
        PartCell c = cell(level, at);
        if (c == null || !c.feels()) return InteractionResult.PASS;
        if (player instanceof ServerPlayer p && c instanceof PartCells.Cell own) {
            Vec3 to = hit.getLocation();
            own.body.touch(new RigidBody.Touch(own.body, own.body.partName(own.index), p, FarZone.far(to.x, to.z) ? c.shown(to) : to, false));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** 挖不动的，创造模式敲一下也不碎。 */
    @Override protected void spawnDestroyParticles(Level level, Player player, BlockPos at, BlockState state) {
        if (like(level, at) != null) super.spawnDestroyParticles(level, player, at, state);
    }

    /** 站在上面滑不滑：看朝上的那一面。 */
    @Override public float getFriction(BlockState state, LevelReader level, BlockPos at, @Nullable Entity entity) {
        PartCell c = cell(level, at);
        float grip = c == null ? -1 : c.box().grip(c.face(new Vec3(0, 1, 0)));
        return grip < 0 ? 0.6F : Surfaces.slick(grip);
    }

    @Override public boolean addLandingEffects(BlockState state, ServerLevel level, BlockPos at, BlockState same, LivingEntity entity, int count) {
        BlockState like = made(level, at);
        if (like != null) level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, like), entity.getX(), entity.getY(), entity.getZ(), count, 0, 0, 0, 0.15);
        return true;
    }

    @Override public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos at, Player player, boolean harvest, FluidState fluid) {
        PartCell c = cell(level, at);
        if (c == null || c.dig() == null) return false;
        if (c instanceof PartCells.Cell own) {
            if (harvest) popResource(level, at, c.dig().item().copy());
            own.body.demolish(own.body.partName(own.index), !player.isCreative());
            return true;
        }
        return super.onDestroyedByPlayer(state, level, at, player, harvest, fluid);
    }
}
