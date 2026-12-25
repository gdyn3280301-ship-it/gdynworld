package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.damage.Digging;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 挖到一半停手，挖掉的留着。 */
@Mixin(ServerPlayerGameMode.class)
public abstract class DigStopMixin {
    @Shadow protected ServerLevel level;
    @Shadow @Final protected ServerPlayer player;
    @Shadow private boolean isDestroyingBlock;
    @Shadow private int destroyProgressStart;
    @Shadow private BlockPos destroyPos;
    @Shadow private int gameTicks;

    @Inject(method = "handleBlockBreakAction", at = @At("HEAD"))
    private void gdynworld$left(BlockPos pos, ServerboundPlayerActionPacket.Action action, Direction face, int max, int sequence, CallbackInfo ci) {
        if (action != ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK || !isDestroyingBlock || !pos.equals(destroyPos)) return;
        Digging.left(level, pos, level.getBlockState(pos).getDestroyProgress(player, player.level(), pos) * (gameTicks - destroyProgressStart));
    }
}
