package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.data.DataSlots;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public abstract class EnchantScript extends ScriptBase {
    public abstract String id();
    public void configure(ScriptEnchant def) {}
    public void onDeal(int level, LivingEntity attacker, Hit hit) {}
    public void onDamaged(int level, LivingEntity victim, Hit hit) {}
    public void onMine(int level, Player player, BlockPos pos, BlockState state) {}

    public static @Nullable ResourceKey<Enchantment> keyOf(String id) {
        return ContentLookup.key(id, DataSlots.enchantHolder(id), Registries.ENCHANTMENT);
    }
}
