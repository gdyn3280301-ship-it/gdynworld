package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.stat.StatSlots;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

public abstract class StatScript extends ScriptBase {
    public abstract String id();
    public void configure(ScriptStats def) {}

    public static @Nullable Stat<ResourceLocation> statOf(String id) {
        var holder = ContentLookup.holder(id, AdditionalSlots.Kind.STAT, StatSlots.POOL, BuiltInRegistries.CUSTOM_STAT);
        return holder == null ? null : Stats.CUSTOM.get(holder.value());
    }

    public final boolean award(Player player, int amount) {
        if (!(player instanceof ServerPlayer serverPlayer) || amount <= 0) return false;
        var stat = statOf(id());
        if (stat == null) return false;
        serverPlayer.awardStat(stat, amount);
        return true;
    }
}
