package com.gaodynasty.lordera.creation;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

public final class CreationSpyglass extends Item implements Equipable {
    public CreationSpyglass(Properties properties) {
        super(properties);
    }

    @Override
    public EquipmentSlot getEquipmentSlot() {
        return EquipmentSlot.HEAD;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("item.lordera_creation.npc_spyglass.inspect").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.lordera_creation.npc_spyglass.open_editor").withStyle(ChatFormatting.GRAY));
    }
}
