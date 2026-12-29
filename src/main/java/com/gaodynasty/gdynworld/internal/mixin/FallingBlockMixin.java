package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 沙子、铁砧已经是物体的一部分：要掉也是整个物体一起掉，不会自己漏下去。 */
@Mixin(FallingBlock.class)
abstract class FallingBlockMixin {
    @Inject(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/item/FallingBlockEntity;fall(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/entity/item/FallingBlockEntity;"),
            cancellable = true, require = 0)
    private void lordera$fall(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (!com.gaodynasty.gdynworld.internal.config.GdynServerConfig.fallPhysics()) return;
        gdynworld$dispatch(state,level,pos);
        if (level.getBlockState(pos) != state) ci.cancel();
    }

    @org.spongepowered.asm.mixin.Unique
    private static void gdynworld$dispatch(BlockState state, ServerLevel level, BlockPos pos) {
        var signal = com.gaodynasty.gdynworld.api.physics.Bodies.FALL;
        if (signal.listened()) {
            signal.emit(new com.gaodynasty.gdynworld.api.physics.Bodies.Fall(level,pos.immutable(),state));
        }
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void gdynworld$aboard(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (!FarZone.far(pos)) return;
        if (level instanceof com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel
                && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.fallPhysics()
                && FallingBlock.isFree(level.getBlockState(pos.below())))
            gdynworld$dispatch(state,level,pos);
        ci.cancel();
    }
}
