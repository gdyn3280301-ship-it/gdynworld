package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.portal.Door;
import com.gaodynasty.gdynworld.internal.portal.Holes;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockCollisions;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.function.BiFunction;

/** 传送门开在墙上时，门洞那一块不挡人。没有门的时候只多判一次空。 */
@Mixin(BlockCollisions.class)
public class BlockCollisionsMixin {
    @Shadow @Final private BlockPos.MutableBlockPos pos;
    @Shadow @Final private AABB box;
    @Unique private boolean gdynworld$lazy;
    @Unique private VoxelShape gdynworld$query;

    // 原版只在碰到非空且非整格的形状时读取 entityShape。
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "<init>",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/shapes/Shapes;create(Lnet/minecraft/world/phys/AABB;)Lnet/minecraft/world/phys/shapes/VoxelShape;"))
    private VoxelShape gdynworld$defer(AABB bounds, com.llamalad7.mixinextras.injector.wrapoperation.Operation<VoxelShape> original) {
        if (!com.gaodynasty.gdynworld.internal.config.GdynServerConfig.lazyCollisionShapes()) return original.call(bounds);
        gdynworld$lazy = true;
        return net.minecraft.world.phys.shapes.Shapes.empty();
    }

    @ModifyExpressionValue(method = "computeNext", at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.GETFIELD,
            target = "Lnet/minecraft/world/level/BlockCollisions;entityShape:Lnet/minecraft/world/phys/shapes/VoxelShape;"))
    private VoxelShape gdynworld$queryShape(VoxelShape vanilla) {
        if (!gdynworld$lazy) return vanilla;
        if (gdynworld$query == null) gdynworld$query = com.gaodynasty.gdynworld.internal.physics.movement.QueryShapes.of(box);
        return gdynworld$query;
    }

    @Unique private @Nullable List<Door> gdynworld$holes;

    @Inject(method = "<init>(Lnet/minecraft/world/level/CollisionGetter;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;ZLjava/util/function/BiFunction;)V", at = @At("TAIL"))
    private void gdynworld$holes(CollisionGetter level, Entity entity, AABB box, boolean suffocating, BiFunction<?, ?, ?> made, CallbackInfo ci) {
        gdynworld$holes = Holes.of(entity, box);
    }

    @ModifyExpressionValue(method = "computeNext", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;"))
    private VoxelShape gdynworld$carve(VoxelShape shape) {
        return gdynworld$holes == null ? shape : Holes.carve(gdynworld$holes, shape, pos);
    }
}
