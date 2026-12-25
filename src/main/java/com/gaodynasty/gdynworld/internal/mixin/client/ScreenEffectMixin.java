package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.portal.Holes;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 眼睛凑在墙上的传送门口，不把墙的贴图糊在眼前。 */
@Mixin(ScreenEffectRenderer.class)
public class ScreenEffectMixin {
    @Inject(method = "getOverlayBlock", at = @At("RETURN"), cancellable = true)
    private static void gdynworld$doorway(Player player, CallbackInfoReturnable<Pair<BlockState, BlockPos>> ci) {
        if (ci.getReturnValue() != null && Holes.clear(player)) ci.setReturnValue(null);
    }
}
