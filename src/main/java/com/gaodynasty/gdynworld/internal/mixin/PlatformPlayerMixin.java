package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.movement.CarryHistory;
import com.gaodynasty.gdynworld.internal.physics.movement.Movement;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class PlatformPlayerMixin implements CarryHistory.Listener {
    @Shadow public ServerPlayer player;
    @Shadow private double firstGoodX,firstGoodY,firstGoodZ,lastGoodX,lastGoodY,lastGoodZ;

    @Shadow private Vec3 awaitingPositionFromClient;

    @Override public boolean gdynworld$waiting() { return awaitingPositionFromClient!=null; }

    @Override public void gdynworld$shiftBaseline(Vec3 d) {
        firstGoodX+=d.x; firstGoodY+=d.y; firstGoodZ+=d.z;
        lastGoodX+=d.x; lastGoodY+=d.y; lastGoodZ+=d.z;
    }

    @ModifyVariable(method="handleMovePlayer",at=@At("HEAD"),argsOnly=true)
    private ServerboundMovePlayerPacket gdynworld$relative(ServerboundMovePlayerPacket packet) {
        return CarryHistory.rebase(player,packet);
    }

    @Inject(method="noBlocksAround",at=@At("RETURN"),cancellable=true)
    private void gdynworld$supported(Entity e,CallbackInfoReturnable<Boolean> result) {
        if(result.getReturnValueZ() && Movement.held(e)) result.setReturnValue(false);
    }

    @Inject(method="isPlayerCollidingWithAnythingNew",at=@At("RETURN"),cancellable=true)
    private void gdynworld$validate(LevelReader level,AABB old,double x,double y,double z,
                                     CallbackInfoReturnable<Boolean> result) {
        // A validated walk over a crest follows two surfaces. Its straight chord cuts the lip.
        // Only sweep the raw packet path if vanilla would overwrite the resolved endpoint.
        if(!result.getReturnValueZ() && player.distanceToSqr(x,y,z)>1e-12 && Movement.crosses(player,old,player.getBoundingBox().move(
                x-player.getX(),y-player.getY(),z-player.getZ())))
            result.setReturnValue(true);
    }
}
