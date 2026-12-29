package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.npc.NpcDirty;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemStack.class)
abstract class NpcStackMixin implements NpcDirty.Watched {
    @Shadow @Final private PatchedDataComponentMap components;
    @Override public void gdynworld$watch(NpcDirty signal) {
        ((NpcDirty.Watched)(Object)components).gdynworld$watch(signal);
    }
    @Override public void gdynworld$changed() {
        ((NpcDirty.Watched)(Object)components).gdynworld$changed();
    }
    @Inject(method = "setCount", at = @At("HEAD"))
    private void gdynworld$count(int count, CallbackInfo ci) { gdynworld$changed(); }
}
