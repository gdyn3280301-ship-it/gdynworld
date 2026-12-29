package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/** A no-packet tick must advance both vanilla clocks. Never suppress forced or periodic resyncs. */
@Mixin(ServerEntity.class)
abstract class QuietTrackingMixin {
    @Shadow @Final private Entity entity;
    @Shadow @Final private int updateInterval;
    @Shadow @Final private VecDeltaCodec positionCodec;
    @Shadow private int tickCount, teleportDelay, lastSentYRot, lastSentXRot, lastSentYHeadRot;
    @Shadow private boolean wasRiding, wasOnGround;
    @Shadow private Vec3 lastSentMovement;
    @Shadow private List<Entity> lastPassengers;

    @Inject(method = "sendChanges", at = @At("HEAD"), cancellable = true, require = 0)
    private void gdynworld$idle(CallbackInfo ci) {
        if (entity.getClass() != GdynNpc.class || !GdynServerConfig.reactiveOptimization()
                || entity.hasImpulse || entity.hurtMarked || entity.isPassenger()
                || !lastPassengers.isEmpty() || !entity.getPassengers().isEmpty()
                || entity.getEntityData().isDirty() || tickCount <= 0) return;
        if (tickCount % updateInterval == 0) {
            if (tickCount % 60 == 0 || teleportDelay >= 400 || wasRiding || wasOnGround != entity.onGround()
                    || !positionCodec.getBase().equals(entity.trackingPosition())
                    || !entity.getDeltaMovement().equals(lastSentMovement)
                    || Mth.floor(entity.getYRot() * 256.0F / 360.0F) != lastSentYRot
                    || Mth.floor(entity.getXRot() * 256.0F / 360.0F) != lastSentXRot
                    || Mth.floor(entity.getYHeadRot() * 256.0F / 360.0F) != lastSentYHeadRot
                    || !((GdynNpc)entity).getAttributes().getAttributesToSync().isEmpty()) return;
            teleportDelay++;
        }
        tickCount++;
        ci.cancel();
    }
}
