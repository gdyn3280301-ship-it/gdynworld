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
 * 带位置的广播（例如声音和方块破坏特效）也会发送给摄像机焦点处于范围内的控制模式玩家。原版已按玩家实体位置发过的包不会再发一次。
 */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Shadow
    @Final
    private List<ServerPlayer> players;

    /** 船上方块所在的隐藏世界里没有玩家：换算到真世界再发。 */
    @Inject(method = "broadcast", at = @At("HEAD"), cancellable = true)
    private void gdynworld$fromHiddenLevel(@Nullable Player except, double x, double y, double z, double radius,
                                           ResourceKey<Level> dimension, Packet<?> packet, CallbackInfo ci) {
        if (com.gaodynasty.gdynworld.internal.physics.space.Aboard.acting()) {
            com.gaodynasty.gdynworld.internal.physics.space.Aboard.out(() -> {
                ((PlayerList) (Object) this).broadcast(except, x, y, z, radius, dimension, packet);
                return null;
            });
            ci.cancel();
        } else if (com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel.route(except, x, y, z, radius, dimension, packet)) ci.cancel();
    }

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
                continue; // 不在控制模式下，或者 原版已经发送
            }
            if (focus.distanceToSqr(x, y, z) < r2) {
                player.connection.send(packet);
            }
        }
    }
}
