package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.portal.Door;
import com.gaodynasty.gdynworld.internal.portal.Holes;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockCollisions;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.function.BiFunction;

/** 传送门开在墙上时，门洞那一块不挡人。没有门的时候只多判一次空。 */
@Mixin(BlockCollisions.class)
public class BlockCollisionsMixin {
    @Unique private @Nullable List<Door> gdynworld$holes;

    @Inject(method = "<init>(Lnet/minecraft/world/level/CollisionGetter;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;ZLjava/util/function/BiFunction;)V", at = @At("TAIL"))
    private void gdynworld$holes(CollisionGetter level, Entity entity, AABB box, boolean suffocating, BiFunction<?, ?, ?> made, CallbackInfo ci) {
        gdynworld$holes = Holes.of(entity, box);
    }

    @WrapOperation(method = "computeNext", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;"))
    private VoxelShape gdynworld$carve(BlockState state, BlockGetter level, BlockPos at, CollisionContext context, Operation<VoxelShape> original) {
        VoxelShape shape = original.call(state, level, at, context);
        return gdynworld$holes == null ? shape : Holes.carve(gdynworld$holes, shape, at);
    }
}
