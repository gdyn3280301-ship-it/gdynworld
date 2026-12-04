package com.gaodynasty.gdynworld.content;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Fx;
import com.gaodynasty.gdynworld.internal.building.Blueprints;
import com.gaodynasty.gdynworld.internal.building.BuildingCategory;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.BuildingSync;
import com.gaodynasty.gdynworld.internal.building.BuildingType;
import com.gaodynasty.gdynworld.internal.building.BuildingTypes;
import com.gaodynasty.gdynworld.internal.building.Interactions;
import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class OrdnanceShop {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "builtin/ordnance_shop");
    private static final int TNT_PRICE = 3;

    private OrdnanceShop() {}

    @SubscribeEvent
    static void register(ServerStartedEvent event) {
        var server = event.getServer();
        var template = Blueprints.get(server.overworld(), ID);
        if (template == null) {
            LogUtils.getLogger().error("Missing ordnance shop blueprint {}", ID);
            return;
        }
        BuildingTypes.get(server).put(new BuildingType(
                ID, "Ordnance Shop", ID, BuildingCategory.NATURAL, template.getSize(), 0, 0, 0));
        Interactions.useCustomStorageInteractions(ID);
        BuildingSync.sendTypes(server);
    }

    @SubscribeEvent
    static void trade(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)
                || player.isSpectator() || player.isShiftKeyDown()) {
            return;
        }
        var level = player.serverLevel();
        var pos = event.getPos();
        if (!level.getBlockState(pos).is(Blocks.LECTERN)) {
            return;
        }
        var shop = BuildingManager.get(level).at(pos);
        if (shop == null || !ID.equals(shop.typeId())) {
            return;
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
        if (!shop.functional() || shop.demolishing() || shop.owner() != null) {
            tell(player, "closed");
            return;
        }

        ItemStack payment = player.getMainHandItem();
        if (!payment.is(Items.EMERALD) || payment.getCount() < TNT_PRICE) {
            tell(player, "price", TNT_PRICE);
            return;
        }
        var inventory = player.getInventory();
        ItemStack tnt = new ItemStack(Items.TNT);
        // 恰好三颗绿宝石会腾出主手槽位，满包时也能完成这一笔。
        if (payment.getCount() > TNT_PRICE
                && inventory.getSlotWithRemainingSpace(tnt) < 0 && inventory.getFreeSlot() < 0) {
            tell(player, "no_room");
            return;
        }

        payment.shrink(TNT_PRICE);
        if (!inventory.add(tnt)) {
            if (payment.isEmpty()) {
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD, TNT_PRICE));
            } else {
                payment.grow(TNT_PRICE);
            }
            tell(player, "no_room");
            return;
        }
        player.containerMenu.broadcastChanges();
        Fx.at(level, Vec3.atBottomCenterOf(pos).add(0, 1.05, 0), Fx.BURST, 0xFF39C883);
        level.playSound(null, pos, SoundEvents.VILLAGER_YES, SoundSource.BLOCKS, 0.65F, 1.0F);
        tell(player, "bought", TNT_PRICE);
    }

    private static void tell(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable("message.gdynworld.ordnance_shop." + key, args), true);
    }
}
