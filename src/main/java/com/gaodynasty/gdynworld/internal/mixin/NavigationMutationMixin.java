package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.npc.ai.path.NavigationIndex;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PathNavigation.class)
abstract class NavigationMutationMixin {
    @Shadow @Final protected Mob mob;
    @Inject(method = "moveTo(Lnet/minecraft/world/level/pathfinder/Path;D)Z", at = @At("HEAD"))
    private void gdynworld$path(CallbackInfoReturnable<Boolean> ci) { NavigationIndex.changed(mob); }
    @Inject(method = {"recomputePath", "stop"}, at = @At("HEAD"))
    private void gdynworld$reset(CallbackInfo ci) { NavigationIndex.changed(mob); }
}
