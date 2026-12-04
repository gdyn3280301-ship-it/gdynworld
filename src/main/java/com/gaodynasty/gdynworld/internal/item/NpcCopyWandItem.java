package com.gaodynasty.gdynworld.internal.item;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.library.NpcLibrary;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * NPC 复制法杖（只有 OP 能用）：右键一个 NPC 把它记进复制库的「未分类」（背包、装备、脚本和参数、属性）；
 * 对着空气右键打开复制库，选一条放在看着的地方。控制模式里用 Q+U 或工具栏按钮打开同一个库。
 */
public class NpcCopyWandItem extends Item {
    public NpcCopyWandItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof GdynNpc npc)) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer sp) {
            NpcLibrary.recordOne(sp, npc);
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!player.hasPermissions(2)) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.translatable("message.gdynworld.ops_only"), true);
            }
            return InteractionResultHolder.fail(stack);
        }
        if (level.isClientSide) {
            com.gaodynasty.gdynworld.internal.client.npc.NpcLibraryClient.openStandalone();
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }
}
