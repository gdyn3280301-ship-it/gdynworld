package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.physics.space.HullBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;

/**
 * 画从世界里拿起来的方块时看到的世界，用的是它们原来的坐标。{@code home}：还在原地，周围的地和墙照样投下暗角，光也是那里的；
 * 不在原地了就只剩它们自己。两种画出来的面一样多，只差明暗，所以能从一种慢慢变成另一种。
 */
record Skin(ClientPieces.Piece piece, ClientSpace space, boolean home) implements BlockAndTintGetter {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    BlockPos at(BlockPos hidden) {
        return hidden.subtract(piece.base).offset(piece.skin);
    }

    private BlockPos hidden(BlockPos pos) {
        return pos.subtract(piece.skin).offset(piece.base);
    }

    private BlockState own(BlockPos pos) {
        return piece.cells.contains(BlockPos.asLong(pos.getX() - piece.skin.getX(), pos.getY() - piece.skin.getY(), pos.getZ() - piece.skin.getZ())) ? space.getBlockState(hidden(pos)) : AIR;
    }

    @Override public BlockState getBlockState(BlockPos pos) {
        BlockState s = own(pos);
        if (!home || !s.isAir()) return s;
        s = space.real.getBlockState(pos);
        // 只借它的暗角，不能让它挡掉我们的面：待会儿一动，那一面就露出来了
        if (s.isSolidRender(space.real, pos)) return HullBlock.shade();
        return s.canOcclude() || s.getBlock() instanceof net.minecraft.world.level.block.HalfTransparentBlock ? AIR : s;
    }

    @Override public int getBrightness(LightLayer type, BlockPos pos) {
        BlockPos c = pos.subtract(piece.skin);
        int own = type == LightLayer.SKY ? piece.light.sky(c) : piece.light.block(c);
        if (!home) return own;
        BlockState s = own(pos);
        if (!s.isAir() && s.isSolidRender(this, pos)) return 0;
        int there = space.real.getBrightness(type, pos);
        return type == LightLayer.SKY ? Math.max(0, own + there - 15) : Math.max(own, there);
    }

    @Override public int getBlockTint(BlockPos pos, ColorResolver resolver) { return space.real.getBlockTint(pos, resolver); }
    @Override public float getShade(Direction d, boolean shade) { return space.real.getShade(d, shade); }
    @Override public float getShade(float x, float y, float z, boolean shade) { return space.real.getShade(x, y, z, shade); }
    @Override public LevelLightEngine getLightEngine() { return space.real.getLightEngine(); }
    @Override public @Nullable BlockEntity getBlockEntity(BlockPos pos) { return own(pos).isAir() ? null : space.getBlockEntity(hidden(pos)); }
    @Override public FluidState getFluidState(BlockPos pos) { return own(pos).getFluidState(); }
    @Override public ModelData getModelData(BlockPos pos) { return space.getModelData(hidden(pos)); }
    @Override public int getHeight() { return space.real.getHeight(); }
    @Override public int getMinBuildHeight() { return space.real.getMinBuildHeight(); }
}
