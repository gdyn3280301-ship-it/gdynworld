package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.potion.PotionSlots;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.Potion;

import java.util.ArrayList;
import java.util.List;

/** Define a drinkable vanilla potion backed by script effects. */
public final class ScriptPotion implements AdditionalSlots.Definition {
    private record Effect(String id, int ticks, int level) {}

    private final String id;
    private final List<Effect> effects = new ArrayList<>();
    private Holder<Potion> from;
    private Item ingredient;

    private ScriptPotion(String id) { this.id = AdditionalSlots.requireId(id); }

    public static ScriptPotion define(String id) { return new ScriptPotion(id); }

    public ScriptPotion effect(String scriptId, int ticks, int amplifier) {
        if (ticks <= 0 || amplifier < 0 || amplifier > 255) {
            throw new IllegalArgumentException("Invalid effect duration or amplifier");
        }
        effects.add(new Effect(scriptId, ticks, amplifier));
        return this;
    }

    public ScriptPotion brew(Holder<Potion> from, Item ingredient) {
        this.from = from;
        this.ingredient = ingredient;
        return this;
    }

    public ItemStack stack() { return PotionSlots.stack(id); }

    @Override public String id() { return id; }
    @Override public AdditionalSlots.Kind kind() { return AdditionalSlots.Kind.POTION; }

    @Override
    public CompoundTag encode(MinecraftServer server) {
        var tag = new CompoundTag();
        var rows = new ListTag();
        for (Effect e : effects) {
            var slot = com.gaodynasty.gdynworld.internal.script.ScriptEffects.claim(server, e.id);
            if (slot == null) {
                continue;
            }
            var row = new CompoundTag();
            row.putString("effect", BuiltInRegistries.MOB_EFFECT.getKey(slot).toString());
            row.putInt("duration", e.ticks);
            row.putInt("amplifier", e.level);
            rows.add(row);
        }
        tag.put("effects", rows);
        if (from != null && ingredient != null && rows.size() == effects.size() && !rows.isEmpty()) {
            tag.putString("from", PotionSlots.potionId(from));
            tag.putString("ingredient", BuiltInRegistries.ITEM.getKey(ingredient).toString());
        }
        return tag;
    }
}
