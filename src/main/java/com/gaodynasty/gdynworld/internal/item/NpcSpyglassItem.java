package com.gaodynasty.gdynworld.internal.item;

import com.gaodynasty.gdynworld.internal.client.npc.NpcPeek;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * NPC间谍镜。
 * <ul>
 * <li> Worn在头部或被扣：看NPC显示其状态面板。</li>
 * <li>Hold + right-click on a NPC:输入其视角 ("peek mode"); Shift leaves.</li>
 * </ul>
 * 通过原版 {@link Equipable} 装备到头盔槽，行为与其他头部物品相同。这里的视觉效果在客户端处理。
 */
public class NpcSpyglassItem extends Item implements Equipable {
    public NpcSpyglassItem(Properties properties) {
        super(properties);
    }

    @Override
    public EquipmentSlot getEquipmentSlot() {
        return EquipmentSlot.HEAD;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide && NpcPeek.tryStartFromCrosshair()) {
            return InteractionResultHolder.success(stack);
        }
        return InteractionResultHolder.pass(stack);
    }
}
