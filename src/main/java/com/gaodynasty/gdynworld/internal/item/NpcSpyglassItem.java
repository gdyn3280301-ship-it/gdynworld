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
 * NPC spyglass.
 * <ul>
 *   <li>Worn on the head or held: looking at an NPC shows its status panel.</li>
 *   <li>Held + right-click on an NPC: enter its point of view ("peek mode"); Shift leaves.</li>
 * </ul>
 * Wearable through vanilla {@link Equipable}, so it goes in the helmet slot like any head item.
 * Everything here is visual, so the work happens on the client.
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
