package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.damage.Digging;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 坏了几成的方块只用挖剩下的。 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class DigProgressMixin {
    @ModifyReturnValue(method = "getDestroyProgress", at = @At("RETURN"))
    private float gdynworld$worn(float progress, Player player, BlockGetter level, BlockPos pos) {
        return Digging.faster(progress, level, pos);
    }
}
