package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.npc.ai.path.NavigationIndex;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.level.ServerLevel$EntityCallbacks")
abstract class NavigationMembershipMixin {
    @Inject(method = {"onTrackingStart(Lnet/minecraft/world/entity/Entity;)V",
            "onTrackingEnd(Lnet/minecraft/world/entity/Entity;)V"}, at = @At("RETURN"))
    private void gdynworld$invalidate(Entity entity, CallbackInfo ci) {
        if (entity instanceof Mob && entity.level() instanceof ServerLevel level) {
            var index = ((NavigationIndex.Owner)level).gdynworld$navigation();
            if (index != null) index.reset();
        }
    }

    @Inject(method = "onSectionChange(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"))
    private void gdynworld$moved(Entity entity, CallbackInfo ci) {
        if (entity instanceof Mob mob) NavigationIndex.changed(mob);
    }
}
