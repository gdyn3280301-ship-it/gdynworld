package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.state.Burning;
import net.minecraft.core.MappedRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 标签换了，按标签记着的答案都作废。 */
@Mixin(MappedRegistry.class)
public abstract class RegistryTagsMixin {
    @Inject(method = {"bindTags", "resetTags"}, at = @At("RETURN"))
    private void gdynworld$stale(CallbackInfo ci) {
        Burning.stale();
    }
}
