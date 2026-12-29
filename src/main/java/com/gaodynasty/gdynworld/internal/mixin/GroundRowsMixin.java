package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.movement.GroundRows;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunkSection.class)
abstract class GroundRowsMixin implements GroundRows {
    // Zero = not built. A cell cannot be both solid and unsafe, so -1 is free.
    @Unique private int gdynworld$revision;
    @Override public int gdynworld$revision() { return gdynworld$revision; }
    @Unique private int[] gdynworld$rows;
    @Unique private long[] gdynworld$clearSweeps;

    // One section only. Masks use 16 bits each, Z/Y ranges four bits per endpoint.
    // Clip vertical tests to this slice. The sweep spans at most ten rows.
    @Override
    public boolean gdynworld$clear(int halo, int inside, int start, int end, int near, int far,
                                    int low, int high, int feet, int top) {
        int footOffset = Math.clamp(feet - low, 0, high - low + 2);
        int topCount = Math.clamp(top - low + 1, 0, high - low + 1);
        long key = halo | ((long)inside << 16) | ((long)start << 32) | ((long)end << 36)
                | ((long)near << 40) | ((long)far << 44) | ((long)low << 48) | ((long)high << 52)
                | ((long)footOffset << 56) | ((long)topCount << 60);
        int slot = (int)((key * 0x9E3779B97F4A7C15L) >>> 59);
        if (gdynworld$clearSweeps == null) gdynworld$clearSweeps = new long[32];
        if (gdynworld$clearSweeps[slot] == key) return true;
        for (int y = low; y <= high; y++) {
            boolean floor = y == feet - 1;
            for (int z = start; z <= end; z++) {
                int bits = gdynworld$groundRow(y, z);
                if (((bits >>> 16) & halo) != 0) return false;
                if (inside == 0 || z < near || z > far) continue;
                if (floor ? (bits & inside) != inside : y >= feet && y <= top && (bits & inside) != 0) return false;
            }
        }
        gdynworld$clearSweeps[slot] = key;
        return true;
    }

    @Override
    public int gdynworld$groundRow(int y, int z) {
        int index = y * 16 + z;
        if (gdynworld$rows == null) gdynworld$rows = new int[256];
        int packed = gdynworld$rows[index];
        if (packed != 0) return packed - 1;
        LevelChunkSection section = (LevelChunkSection)(Object)this;
        int bits = 0;
        for (int x = 0; x < 16; x++) {
            BlockState state = section.getBlockState(x, y, z);
            Block block = state.getBlock();
            if (block == Blocks.AIR || block == Blocks.CAVE_AIR || block == Blocks.VOID_AIR) continue;
            if ((block.getClass() == Block.class || block == Blocks.GRASS_BLOCK)
                    && !state.hasLargeCollisionShape() && state.getFluidState().isEmpty()
                    && state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) == Shapes.block()) {
                bits |= 1 << x;
            } else {
                bits |= 1 << (16 + x);
            }
        }
        gdynworld$rows[index] = bits + 1;
        return bits;
    }

    @Inject(method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("RETURN"))
    private void gdynworld$changed(int x, int y, int z, BlockState state, boolean lock,
                                   CallbackInfoReturnable<BlockState> result) {
        if (result.getReturnValue() != state) gdynworld$revision++;
        if (gdynworld$rows != null && result.getReturnValue() != state) {
            gdynworld$rows[(y & 15) * 16 + (z & 15)] = 0;
            if (gdynworld$clearSweeps != null) java.util.Arrays.fill(gdynworld$clearSweeps, 0L);
        }
    }

    @Inject(method = {"recalcBlockCounts", "read"}, at = @At("HEAD"))
    private void gdynworld$reset(CallbackInfo ci) {
        gdynworld$revision++;
        gdynworld$rows = null;
        gdynworld$clearSweeps = null;
    }
}
