package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.portal.Reach;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** 隔着传送门点、挖、打：够不够得着、朝向，都按门那边对应的位置算。 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ReachPacketMixin {
    @Shadow public ServerPlayer player;

    @WrapMethod(method = "handleUseItemOn")
    private void gdynworld$use(ServerboundUseItemOnPacket m, Operation<Void> vanilla) {
        Reach.act(player, () -> vanilla.call(m));
    }

    @WrapMethod(method = "handleInteract")
    private void gdynworld$interact(ServerboundInteractPacket m, Operation<Void> vanilla) {
        Reach.act(player, () -> vanilla.call(m));
    }

    @WrapMethod(method = "handlePlayerAction")
    private void gdynworld$dig(ServerboundPlayerActionPacket m, Operation<Void> vanilla) {
        switch (m.getAction()) {
            case START_DESTROY_BLOCK, STOP_DESTROY_BLOCK, ABORT_DESTROY_BLOCK -> Reach.dig(player, m.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                    m.getAction() == ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, () -> vanilla.call(m));
            default -> vanilla.call(m);   // 扔东西、换手还在原地
        }
    }
}
