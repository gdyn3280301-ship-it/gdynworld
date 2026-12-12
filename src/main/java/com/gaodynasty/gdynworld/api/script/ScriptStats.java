package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.stat.StatSlots;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;
import org.jetbrains.annotations.Nullable;

/** A persistent vanilla custom statistic. */
public final class ScriptStats implements AdditionalSlots.Definition {
    private final String id;

    private ScriptStats(String id) { this.id = AdditionalSlots.requireId(id); }

    public static ScriptStats define(String id) { return new ScriptStats(id); }

    @Nullable
    public Stat<ResourceLocation> stat() {
        int index = AdditionalSlots.index(kind(), id);
        return index < 0 ? null : Stats.CUSTOM.get(StatSlots.POOL.get(index));
    }

    public boolean award(ServerPlayer player, int amount) {
        var stat = stat();
        if (stat == null || amount <= 0) {
            return false;
        }
        player.awardStat(stat, amount);
        return true;
    }

    @Override public String id() { return id; }
    @Override public AdditionalSlots.Kind kind() { return AdditionalSlots.Kind.STAT; }
    @Override public CompoundTag encode(MinecraftServer server) { return new CompoundTag(); }
}
