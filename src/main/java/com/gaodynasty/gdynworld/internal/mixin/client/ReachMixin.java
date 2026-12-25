package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.portal.ClientReach;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;

/** 隔着传送门点、挖、打。包在最外面：里面再换算到船上。 */
@Mixin(value = MultiPlayerGameMode.class, priority = 1500)
public abstract class ReachMixin {
    @WrapMethod(method = "useItemOn")
    private InteractionResult gdynworld$use(LocalPlayer p, InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> vanilla) {
        return ClientReach.on(() -> vanilla.call(p, hand, hit));
    }

    @WrapMethod(method = "startDestroyBlock")
    private boolean gdynworld$start(BlockPos at, Direction face, Operation<Boolean> vanilla) {
        return ClientReach.on(() -> vanilla.call(at, face));
    }

    @WrapMethod(method = "continueDestroyBlock")
    private boolean gdynworld$dig(BlockPos at, Direction face, Operation<Boolean> vanilla) {
        return ClientReach.on(() -> vanilla.call(at, face));
    }

    @WrapMethod(method = "attack")
    private void gdynworld$attack(Player p, Entity target, Operation<Void> vanilla) {
        ClientReach.on(() -> vanilla.call(p, target));
    }

    @WrapMethod(method = "interact")
    private InteractionResult gdynworld$interact(Player p, Entity target, InteractionHand hand, Operation<InteractionResult> vanilla) {
        return ClientReach.on(() -> vanilla.call(p, target, hand));
    }

    @WrapMethod(method = "interactAt")
    private InteractionResult gdynworld$interactAt(Player p, Entity target, EntityHitResult ray, InteractionHand hand, Operation<InteractionResult> vanilla) {
        return ClientReach.on(() -> vanilla.call(p, target, ray, hand));
    }
}
