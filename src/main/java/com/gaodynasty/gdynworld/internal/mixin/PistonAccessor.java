package com.gaodynasty.gdynworld.internal.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(PistonMovingBlockEntity.class)
public interface PistonAccessor {
    @Accessor("progress") float gdynworld$progress();
    @Invoker("getCollisionRelatedBlockState") BlockState gdynworld$pushing();
    @Invoker("moveByPositionAndProgress") static AABB gdynworld$at(BlockPos pos, AABB box, PistonMovingBlockEntity piston) { throw new AssertionError(); }
    @Invoker("getMovement") static double gdynworld$movement(AABB head, Direction way, AABB body) { throw new AssertionError(); }
}
