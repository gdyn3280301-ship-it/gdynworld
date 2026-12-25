package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.redstone.WireSolver;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 红石线该变强度时整片一起算，见 {@link WireSolver}。线已经不在了（刚被挖掉）照原版。 */
@Mixin(RedStoneWireBlock.class)
abstract class RedstoneWireMixin {
    @Shadow private boolean shouldSignal;

    @Inject(method = "updatePowerStrength", at = @At("HEAD"), cancellable = true)
    private void gdynworld$together(Level level, BlockPos pos, BlockState state, CallbackInfo ci) {
        // 别的模组继承出来的线可能有自己的规则
        if (!(level instanceof ServerLevel server) || (Object) this.getClass() != RedStoneWireBlock.class || !GdynServerConfig.fastRedstone() || level.getBlockState(pos) != state) return;
        WireSolver.update(server, pos, state, at -> gdynworld$outside(server, at));
        ci.cancel();
    }

    @Unique
    private int gdynworld$outside(ServerLevel level, BlockPos pos) {
        shouldSignal = false;
        int power = level.getBestNeighborSignal(pos);
        shouldSignal = true;
        return power;
    }
}
