package com.gaodynasty.gdynworld.internal.item;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.script.ScriptNet;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** OP 右键编辑目标脚本，潜行时优先编辑自己。 */
@EventBusSubscriber(modid = "gdynworld")
public class ScriptWandItem extends Item {
    public ScriptWandItem(Properties properties) {
        super(properties);
    }

    // 在实体自己的交互（例如村民交易）消费事件之前处理潜行。
    @SubscribeEvent
    static void sneakOnEntity(PlayerInteractEvent.EntityInteractSpecific event) {
        Player player = event.getEntity();
        if (player.isShiftKeyDown() && event.getItemStack().getItem() instanceof ScriptWandItem) {
            event.setCancellationResult(editSelf(player));
            event.setCanceled(true);
        }
    }

    private static InteractionResult editSelf(Player player) {
        if (player instanceof ServerPlayer op && allowed(op)) ScriptNet.openPlayerEditor(op, op);
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!player.isShiftKeyDown()) return super.use(level, player, hand);
        return new InteractionResultHolder<>(editSelf(player), player.getItemInHand(hand));
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (player.isShiftKeyDown()) return editSelf(player);
        if (!(target instanceof GdynNpc || target instanceof Player)) return InteractionResult.PASS;
        if (player instanceof ServerPlayer op && allowed(op)) {
            if (target instanceof ServerPlayer other) ScriptNet.openPlayerEditor(op, other);
            else if (target instanceof GdynNpc npc) ScriptNet.openEditor(op, npc, null);
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getPlayer() != null && context.getPlayer().isShiftKeyDown()) return editSelf(context.getPlayer());
        if (!(context.getPlayer() instanceof ServerPlayer player)) return InteractionResult.SUCCESS;
        BuildingInstance building = ScriptNet.buildingAt(player, context.getClickedPos());
        if (building == null) {
            player.displayClientMessage(Component.translatable("message.gdynworld.script_wand_no_target"), true);
            return InteractionResult.FAIL;
        }
        if (allowed(player)) ScriptNet.openEditor(player, null, building);
        return InteractionResult.CONSUME;
    }

    private static boolean allowed(ServerPlayer player) {
        if (player.hasPermissions(2)) return true;
        player.displayClientMessage(Component.translatable("message.gdynworld.ops_only"), true);
        return false;
    }
}
