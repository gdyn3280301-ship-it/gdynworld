package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.control.ControlListeners;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Positional broadcasts (sounds, block-break effects...) also reach players in control mode whose
 * camera focus is within range, not only players whose body is. Players already reached by
 * vanilla's check are skipped, so nobody gets a packet twice.
 */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Shadow
    @Final
    private List<ServerPlayer> players;

    @Inject(method = "broadcast", at = @At("TAIL"))
    private void gdynworld$alsoNearControlFocus(@Nullable Player except, double x, double y, double z, double radius,
                                                 ResourceKey<Level> dimension, Packet<?> packet, CallbackInfo ci) {
        double r2 = radius * radius;
        for (ServerPlayer player : players) {
            if (player == except || player.level().dimension() != dimension) {
                continue;
            }
            Vec3 focus = ControlListeners.focusOf(player);
            if (focus == null || player.distanceToSqr(x, y, z) < r2) {
                continue; // not in control mode, or vanilla already sent it
            }
            if (focus.distanceToSqr(x, y, z) < r2) {
                player.connection.send(packet);
            }
        }
    }
}
