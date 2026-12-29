package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.physics.ClientAboard;
import com.gaodynasty.gdynworld.internal.client.physics.ClientBodies;
import com.gaodynasty.gdynworld.internal.client.physics.FinePlace;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import com.gaodynasty.gdynworld.internal.physics.space.PartCell;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;

/** 客户端先放一遍的那一下，和服务端一样换算过去再做，放下去的朝向才对。 */
@Mixin(MultiPlayerGameMode.class)
public abstract class ClientAboardMixin {
    @WrapMethod(method = "useItemOn")
    private InteractionResult gdynworld$use(LocalPlayer p, InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> vanilla) {
        // 点的是模型：原样告诉服务端点了哪个零件的哪里，放的那一格两边各自算
        if (FarZone.ship(p.level(), hit.getBlockPos()) instanceof PartCell part) {
            if (hand == InteractionHand.MAIN_HAND && FinePlace.transforming(hit))
                return FinePlace.use(p, hand, hit, () -> vanilla.call(p, hand, FarZone.inside(part, hit)));
            return part.feels() || ClientBodies.takes(part, p, hand) ? vanilla.call(p, hand, FarZone.inside(part, hit)) : InteractionResult.PASS;
        }
        return FinePlace.use(p, hand, hit, () -> ClientAboard.on(hit.getBlockPos(), ship -> vanilla.call(p, hand, ship == null ? hit : FarZone.inside(ship, hit))));
    }

    @WrapMethod(method = "performUseItemOn")
    private InteractionResult gdynworld$perform(LocalPlayer p, InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> vanilla) {
        if (FinePlace.placing()) return FinePlace.perform(p, hit, to -> vanilla.call(p, hand, to));
        if (!(FarZone.ship(p.level(), hit.getBlockPos()) instanceof PartCell part)) return vanilla.call(p, hand, hit);
        var stack = p.getItemInHand(hand);
        if (!stack.isEmpty() && !p.getCooldowns().isOnCooldown(stack.getItem())) {
            var r = stack.onItemUseFirst(new net.minecraft.world.item.context.UseOnContext(p.level(), p, hand, stack, hit));
            if (r != InteractionResult.PASS) return r;
        }
        if (part.feels() && !(p.isSecondaryUseActive() && !(p.getMainHandItem().isEmpty() && p.getOffhandItem().isEmpty()))) return vanilla.call(p, hand, hit);
        return ClientBodies.takes(part, p, hand) ? ClientBodies.use(part, hit, to -> vanilla.call(p, hand, to)) : InteractionResult.PASS;
    }

    @WrapMethod(method = "startDestroyBlock")
    private boolean gdynworld$start(BlockPos at, Direction face, Operation<Boolean> vanilla) {
        return ClientAboard.on(at, ship -> vanilla.call(at, face));
    }

    @WrapMethod(method = "continueDestroyBlock")
    private boolean gdynworld$dig(BlockPos at, Direction face, Operation<Boolean> vanilla) {
        return ClientAboard.on(at, ship -> vanilla.call(at, face));
    }
}
