package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.space.Aboard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 船上打开的箱子、熔炉：问「还够不够得着」时把玩家换算到隐藏世界里再问。 */
@Mixin({Player.class, ServerPlayer.class, ServerGamePacketListenerImpl.class})
public abstract class AboardMenuMixin {
    @WrapOperation(method = "*", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;stillValid(Lnet/minecraft/world/entity/player/Player;)Z"))
    private boolean gdynworld$stillValid(AbstractContainerMenu menu, Player player, Operation<Boolean> vanilla) {
        return com.gaodynasty.gdynworld.internal.portal.Reach.valid(menu, player, () -> Aboard.valid(menu, player, () -> vanilla.call(menu, player)));
    }
}
