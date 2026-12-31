package com.gaodynasty.gdynworld.internal.concurrent;

import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.extensions.IItemExtension;
import net.neoforged.neoforge.common.extensions.IItemStackExtension;
import net.neoforged.neoforge.event.enchanting.GetEnchantmentLevelEvent;

/** Skip the mutable copy only when the complete gameplay enchantment query is known empty. */
public final class EmptyEquipment {
    private EmptyEquipment() {}

    private static final FastEvents.Gate LEVEL_EVENTS = FastEvents.gate(GetEnchantmentLevelEvent.class);
    private static final boolean STANDARD_STACK = standardStack();

    private static boolean standardStack() {
        try {
            return ItemStack.class.getMethod("getAllEnchantments", HolderLookup.RegistryLookup.class)
                    .getDeclaringClass() == IItemStackExtension.class;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static final ClassValue<Boolean> DEFAULT_QUERY = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("getAllEnchantments", ItemStack.class, HolderLookup.RegistryLookup.class)
                        .getDeclaringClass() == IItemExtension.class;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    };

    public static boolean canSkip(ItemStack stack) {
        return noLevelListeners() && plain(stack);
    }

    public static boolean noLevelListeners() {
        return STANDARD_STACK && !LEVEL_EVENTS.hasListeners();
    }

    public static boolean plain(ItemStack stack) {
        return DEFAULT_QUERY.get(stack.getItem().getClass()) && stack.getTagEnchantments().isEmpty();
    }
}
