package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.state.Burning;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 见 {@link Burning}。 */
@Mixin(NodeEvaluator.class)
public abstract class NodeEvaluatorMixin {
    @Inject(method = "isBurningBlock", at = @At("HEAD"), cancellable = true)
    private static void gdynworld$known(BlockState state, CallbackInfoReturnable<Boolean> cir) {
        int k = ((Burning.Known) state).gdynworld$burning();
        if (k >> 1 == Burning.age()) cir.setReturnValue((k & 1) != 0);
    }

    @Inject(method = "isBurningBlock", at = @At("RETURN"))
    private static void gdynworld$learn(BlockState state, CallbackInfoReturnable<Boolean> cir) {
        ((Burning.Known) state).gdynworld$setBurning(Burning.age() << 1 | (cir.getReturnValueZ() ? 1 : 0));
    }
}
