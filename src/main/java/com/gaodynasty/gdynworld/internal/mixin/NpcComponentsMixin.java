package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.npc.NpcDirty;
import net.minecraft.core.component.PatchedDataComponentMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PatchedDataComponentMap.class)
abstract class NpcComponentsMixin implements NpcDirty.Watched {
    @Unique private NpcDirty gdynworld$observer;

    @Override public void gdynworld$watch(NpcDirty signal) {
        // A shared stack must not silently stop notifying its previous wearer.
        if (gdynworld$observer != signal) {
            gdynworld$changed();
            gdynworld$observer = signal;
        }
    }

    @Override public void gdynworld$changed() {
        if (gdynworld$observer != null) gdynworld$observer.dirty();
    }

    @Inject(method = "ensureMapOwnership", at = @At("HEAD"))
    private void gdynworld$mutating(CallbackInfo ci) { gdynworld$changed(); }
}
