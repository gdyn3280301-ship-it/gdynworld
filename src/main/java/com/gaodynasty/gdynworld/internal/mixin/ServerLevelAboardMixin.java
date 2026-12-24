package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 同 {@link LevelAboardMixin}：通知客户端、往那里生成实体，也转给隐藏世界。 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelAboardMixin {
    /** 换一个实体推进，上一个打的射线就不作数了。 */
    @Inject(method = "tickNonPassenger", at = @At("HEAD"))
    private void gdynworld$next(Entity e, CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.physics.space.Landing.forget();
    }

    @Inject(method = "sendBlockUpdated", at = @At("HEAD"), cancellable = true)
    private void gdynworld$aboard(BlockPos pos, BlockState from, BlockState to, int flags, CallbackInfo ci) {
        if (!FarZone.far(pos.getX() >> 4, pos.getZ() >> 4)) return;
        Level space = FarZone.space((ServerLevel) (Object) this, pos);
        if (space == null || space == (Object) this) return;
        space.sendBlockUpdated(pos, from, to, flags);
        ci.cancel();
    }

    @Inject(method = "destroyBlockProgress", at = @At("HEAD"), cancellable = true)
    private void gdynworld$crack(int breaker, BlockPos pos, int progress, CallbackInfo ci) {
        Level space = FarZone.space((ServerLevel) (Object) this, pos);
        if (space == null || space == (Object) this) return;
        space.destroyBlockProgress(breaker, pos, progress);
        ci.cancel();
    }

    @Inject(method = "addFreshEntity", at = @At("HEAD"), cancellable = true)
    private void gdynworld$spawnAboard(Entity e, CallbackInfoReturnable<Boolean> cir) {
        BlockPos pos = e.blockPosition();
        if (!FarZone.far(pos.getX() >> 4, pos.getZ() >> 4)) return;
        Level space = FarZone.space((ServerLevel) (Object) this, pos);
        if (space != null && space != (Object) this) cir.setReturnValue(space.addFreshEntity(e));
    }
}
