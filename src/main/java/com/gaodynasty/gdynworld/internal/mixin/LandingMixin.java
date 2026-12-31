package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.api.physics.Landing;
import com.gaodynasty.gdynworld.internal.physics.backend.LandingTrace;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Both normal movement and validated ServerPlayer movement reach this method. */
@Mixin(Entity.class)
abstract class LandingMixin {
    @Unique private Landing lordera$contact;
    @Unique private LandingTrace lordera$descent;

    @Inject(method = "checkFallDamage", at = @At("HEAD"))
    private void lordera$landing(double dy, boolean ground, BlockState state, BlockPos support, CallbackInfo ci) {
        if (lordera$contact != null) lordera$contact = null;
        if (!GdynServerConfig.entityPhysics() || (!Landing.CONTACT.listened() && !Landing.LANDED.listened())) {
            if (lordera$descent != null) lordera$descent = null;
            return;
        }
        if (!((Object) this instanceof LivingEntity e) || !(e.level() instanceof ServerLevel level)) return;
        if (lordera$descent == null && (dy >= -0.05 || (ground && dy > -0.5 && e.fallDistance == 0))) return;
        if (dy > 0 || e.isPassenger() || e.isSpectator() || e.isFallFlying() || e.isNoGravity()
                || e instanceof Player p && (p.isCreative() || p.getAbilities().flying)
                || e.hasEffect(MobEffects.SLOW_FALLING) || e.hasEffect(MobEffects.LEVITATION)
                || e.onClimbable() || e.isInLava()) {
            if (lordera$descent != null) lordera$descent = null;
            return;
        }
        if (lordera$descent == null) lordera$descent = new LandingTrace();
        LandingTrace d = lordera$descent;
        if (!d.step(level, e, dy, ground) || ground) lordera$descent = null;
        if (ground && d.speed() > 0 && (d.water() > 0 || e.fallDistance > 0)) {
            Landing hit = new Landing(e, support, state, new net.minecraft.world.phys.Vec3(d.vx(), -d.speed(), d.vz()), d.water());
            Landing.CONTACT.emit(hit);
            e.fallDistance = hit.distance();
            if (Landing.LANDED.listened()) lordera$contact = hit;
        }
    }

    @Inject(method = "checkFallDamage", at = @At("RETURN"))
    private void lordera$landed(double dy, boolean ground, BlockState state, BlockPos support, CallbackInfo ci) {
        Landing hit = lordera$contact;
        if (hit == null) return;
        lordera$contact = null;
        Landing.LANDED.emit(hit);
    }
}
