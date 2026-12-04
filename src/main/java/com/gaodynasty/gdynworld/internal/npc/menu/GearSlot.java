package com.gaodynasty.gdynworld.internal.npc.menu;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.jetbrains.annotations.Nullable;

/**
 * 一个装备槽位(armor或手),其规则与玩家自己的装甲槽位相同：只有可以在那里装备的物品，一次一个，捆绑的诅咒被尊重，以及原版的空槽位大纲图标。
 */
public class GearSlot extends Slot {
    private final EquipmentSlot type;
    @Nullable
    private final LivingEntity owner;

    public GearSlot(Container container, int index, int x, int y, EquipmentSlot type, @Nullable LivingEntity owner) {
        super(container, index, x, y);
        this.type = type;
        this.owner = owner;
        ResourceLocation icon = emptyIcon(type);
        if (icon != null) {
            setBackground(InventoryMenu.BLOCK_ATLAS, icon);
        }
    }

    @Nullable
    private static ResourceLocation emptyIcon(EquipmentSlot type) {
        return switch (type) {
            case HEAD -> InventoryMenu.EMPTY_ARMOR_SLOT_HELMET;
            case CHEST -> InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE;
            case LEGS -> InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS;
            case FEET -> InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS;
            case OFFHAND -> InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD;
            default -> null;
        };
    }

    @Override
    public boolean mayPlace(ItemStack stack) {
        if (!type.isArmor()) {
            return true;
        }
        return owner == null || stack.canEquip(type, owner);
    }

    @Override
    public int getMaxStackSize() {
        return type.isArmor() ? 1 : super.getMaxStackSize();
    }

    @Override
    public boolean mayPickup(Player player) {
        ItemStack current = getItem();
        boolean bound = type.isArmor() && !current.isEmpty() && !player.isCreative()
                && EnchantmentHelper.has(current, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE);
        return !bound && super.mayPickup(player);
    }
}
