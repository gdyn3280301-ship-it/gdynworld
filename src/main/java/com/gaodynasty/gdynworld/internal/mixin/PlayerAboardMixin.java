package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.space.Aboard;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import com.gaodynasty.gdynworld.internal.physics.space.Building;
import com.gaodynasty.gdynworld.internal.physics.space.Layers;
import com.gaodynasty.gdynworld.internal.physics.space.PartCells;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** 原版对方块动手的三个总入口：方块在船上就先把玩家换算过去，里面照跑原版。 */
@Mixin(ServerPlayerGameMode.class)
public abstract class PlayerAboardMixin {
    @Shadow @Final protected ServerPlayer player;

    @WrapMethod(method = "useItemOn")
    private InteractionResult gdynworld$use(ServerPlayer p, Level level, ItemStack stack, InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> vanilla) {
        BlockPos at = hit.getBlockPos();
        var fine = Layers.takeFine(p);
        if (fine != null && level == p.serverLevel() && stack.getItem() instanceof net.minecraft.world.item.BlockItem) {
            if (fine.edit() != null) return hand == InteractionHand.MAIN_HAND ? fine.place(p,stack,hit) : InteractionResult.FAIL;
            Vec3 click = hit.getLocation(), real = FarZone.real(level, click.x, click.y, click.z);
            return Layers.use(p, fine.at(), real == null ? click : real, hit.getDirection(), to -> vanilla.call(p, p.level(), stack, hand, to));
        }
        if (FarZone.ship(p.serverLevel(), at) instanceof PartCells.Cell part)
{
            if (!part.there()) return InteractionResult.PASS;
            if (!stack.isEmpty() && !p.getCooldowns().isOnCooldown(stack.getItem())) {   // 原版的顺序：先问手里的物品抢不抢
                InteractionResult r = stack.onItemUseFirst(new net.minecraft.world.item.context.UseOnContext(p.level(), p, hand, stack, hit));
                if (r != InteractionResult.PASS) return r;
            }
            if (part.feels()) {   // 和点箱子一样：先问方块自己，它不要才是往上放
                InteractionResult r = vanilla.call(p, part.space(), ItemStack.EMPTY, hand, FarZone.inside(part, hit));
                if (r.consumesAction()) return r;
            }
            return stack.isEmpty() ? InteractionResult.PASS : Building.use(p, part, hit, to -> vanilla.call(p, p.level(), stack, hand, to));
        }
        return Aboard.on(p, at, ship -> {
            if (ship == null) return vanilla.call(p, level, stack, hand, hit);
            ship.support(ship.cell(at.relative(hit.getDirection())));
            return vanilla.call(p, ship.level(), stack, hand, FarZone.inside(ship, hit));
        });
    }

    @WrapMethod(method = "handleBlockBreakAction")
    private void gdynworld$dig(BlockPos at, ServerboundPlayerActionPacket.Action action, Direction face, int top, int sequence, Operation<Void> vanilla) {
        // 创造模式一下就「挖掉」，不会问方块挨没挨打
        if (action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK && player.isCreative() && FarZone.ship(player.serverLevel(), at) instanceof PartCells.Cell part && part.dig() == null) {
            if (part.there() && player.canInteractWithBlock(at, 1)) part.space().getBlockState(at).attack(part.space(), at, player);
            return;
        }
        Aboard.on(player, at, ship -> vanilla.call(at, action, face, top, sequence));
    }

    @WrapMethod(method = "destroyBlock")
    private boolean gdynworld$destroy(BlockPos at, Operation<Boolean> vanilla) {
        return Aboard.on(player, at, ship -> {
            boolean done = vanilla.call(at);
            // 船的方块变化随刚体的包走，比原版的「预测确认」晚一点；先单独告诉他，画面才不闪
            if (ship != null) player.connection.send(new ClientboundBlockUpdatePacket(ship.level(), at));
            return done;
        });
    }
}
