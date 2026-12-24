package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.physics.movement.ProjectileSweep;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ProjectileUtil.class)
abstract class PlatformProjectileMixin {
    @ModifyExpressionValue(method="getHitResult",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private static BlockHitResult gdynworld$flight(BlockHitResult block,Vec3 start,Entity projectile,
            java.util.function.Predicate<Entity> filter,Vec3 delta) {
        return ProjectileSweep.clip(block,projectile,start,delta);
    }
}

@Mixin(AbstractArrow.class)
abstract class PlatformArrowMixin {
    @Shadow protected boolean inGround;
    @Shadow private net.minecraft.world.level.block.state.BlockState lastState;
    @Shadow protected abstract void startFalling();
    @Unique private long gdynworld$surface;
    @Unique private Vec3 gdynworld$embedded;

    @ModifyExpressionValue(method="tick",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult gdynworld$arrow(BlockHitResult block) {
        var arrow=(AbstractArrow)(Object)this;
        return arrow.isNoPhysics()?block:ProjectileSweep.clip(block,arrow,arrow.position(),arrow.getDeltaMovement());
    }

    @Inject(method="onHitBlock",at=@At("TAIL"))
    private void gdynworld$embed(BlockHitResult block,CallbackInfo ci) {
        if(block instanceof Colliders.SurfaceHit hit) {
            gdynworld$surface=hit.collider;
            gdynworld$embedded=hit.local;
        }
    }

    @Inject(method="tick",at=@At("HEAD"))
    private void gdynworld$ride(CallbackInfo ci) {
        if(gdynworld$embedded==null) return;
        var arrow=(AbstractArrow)(Object)this;
        if(!inGround || arrow.isNoPhysics()) { gdynworld$embedded=null; return; }
        var pose=Colliders.sample(arrow.level(),gdynworld$surface,1);
        if(pose==null) {
            gdynworld$embedded=null;
            startFalling();
        } else {
            arrow.setPos(pose.world(gdynworld$embedded));
            lastState=arrow.level().getBlockState(arrow.blockPosition());
        }
    }
}

@Mixin(Projectile.class)
abstract class PlatformProjectileBlockMixin {
    // Never send a scene impact to an unrelated real block in the same world cell.
    @Inject(method="onHitBlock",at=@At("HEAD"),cancellable=true)
    private void gdynworld$skipBlock(BlockHitResult result,CallbackInfo ci) {
        var self=(Projectile)(Object)this;
        var ship=com.gaodynasty.gdynworld.internal.physics.space.FarZone.ship(self.level(),result.getBlockPos());
        if(ship!=null && !(ship instanceof com.gaodynasty.gdynworld.internal.physics.space.PartCell)) {   // 标靶、钟、木按钮：照原版告诉船上那一格
            var state=ship.space().getBlockState(result.getBlockPos());
            state.onProjectileHit(ship.space(),state,com.gaodynasty.gdynworld.internal.physics.space.FarZone.inside(ship,result),self);
            ci.cancel();
        } else if(result instanceof Colliders.SurfaceHit) ci.cancel();
    }
}
