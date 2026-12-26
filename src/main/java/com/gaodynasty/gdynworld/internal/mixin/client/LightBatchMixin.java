package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.physics.BreakBurst;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.lighting.LightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Slice only input nodes. Vanilla finishes decrease, increase and publication for each batch.
 * The integrated server never enters the scoped client render call. */
@Mixin(LightEngine.class)
public abstract class LightBatchMixin {
    @Unique private LongOpenHashSet gdynworld$batch;
    @Unique private boolean gdynworld$sliced;

    @Inject(method = "runLightUpdates", at = @At("HEAD"), require = 0)
    private void gdynworld$start(CallbackInfoReturnable<Integer> ci) {
        gdynworld$sliced = false;
    }

    @ModifyExpressionValue(method = "runLightUpdates", require = 0, at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/level/lighting/LightEngine;blockNodesToCheck:Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;"))
    private LongOpenHashSet gdynworld$nodes(LongOpenHashSet pending) {
        if (gdynworld$sliced) return gdynworld$batch;
        if (!BreakBurst.budgeting() || pending.size() <= 64) return pending;
        if (gdynworld$batch == null) gdynworld$batch = new LongOpenHashSet(192);
        gdynworld$batch.clear();
        int limit = BreakBurst.timeLeft() ? 192 : 64;
        var it = pending.iterator();
        for (int n = 0; n < limit && it.hasNext(); n++) {
            gdynworld$batch.add(it.nextLong());
            it.remove();
        }
        gdynworld$sliced = true;
        return gdynworld$batch;
    }
}
