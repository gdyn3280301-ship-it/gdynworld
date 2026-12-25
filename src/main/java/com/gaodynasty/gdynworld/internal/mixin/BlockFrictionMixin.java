package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.backend.Surfaces;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 脚本用 {@code Bodies.surface} 改的滑度，走路、掉落物、船也认。 */
@Mixin(Block.class)
abstract class BlockFrictionMixin {
    @ModifyReturnValue(method = "getFriction", at = @At("RETURN"))
    private float gdynworld$slick(float vanilla) {
        return Surfaces.walk((Block) (Object) this, vanilla);
    }
}
