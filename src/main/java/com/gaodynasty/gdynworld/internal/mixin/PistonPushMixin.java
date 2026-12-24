package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.space.Pistons;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;

/** 船上的活塞推真世界的实体，地上的活塞推物体。 */
@Mixin(PistonMovingBlockEntity.class)
abstract class PistonPushMixin {
    @WrapMethod(method = "moveCollidedEntities")
    private static void gdynworld$push(Level level, BlockPos pos, float progress, PistonMovingBlockEntity piston, Operation<Void> vanilla) {
        if (Pistons.aboard(level, pos, progress, piston)) return;
        vanilla.call(level, pos, progress, piston);
        Pistons.ashore(level, pos, progress, piston);
    }
}
