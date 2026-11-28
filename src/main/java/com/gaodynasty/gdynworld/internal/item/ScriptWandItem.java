package com.gaodynasty.gdynworld.internal.item;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.script.ScriptNet;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;

/**
 * Script wand (ops only; stands in until the NPC wand can do it): right-click an NPC to edit its
 * scripts, or a building to edit the scripts of its type.
 */
public class ScriptWandItem extends Item {
    public ScriptWandItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof GdynNpc npc)) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer serverPlayer && allowed(serverPlayer)) {
            ScriptNet.openEditor(serverPlayer, npc, null);
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getPlayer() instanceof ServerPlayer player)) {
            return InteractionResult.SUCCESS;
        }
        BuildingInstance building = ScriptNet.buildingAt(player, context.getClickedPos());
        if (building == null) {
            player.displayClientMessage(Component.translatable("message.gdynworld.script_wand_no_target"), true);
            return InteractionResult.FAIL;
        }
        if (allowed(player)) {
            ScriptNet.openEditor(player, null, building);
        }
        return InteractionResult.CONSUME;
    }

    private static boolean allowed(ServerPlayer player) {
        if (player.hasPermissions(2)) {
            return true;
        }
        player.displayClientMessage(Component.translatable("message.gdynworld.ops_only"), true);
        return false;
    }
}
