package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.content.ArmorSlots;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ArmorMaterial;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Script-defined material for the four native armor slots. */
public final class ScriptArmor implements AdditionalSlots.Definition {
    private final String id;
    private final CompoundTag values = new CompoundTag();

    private ScriptArmor(String id) { this.id = AdditionalSlots.requireId(id); }

    public static ScriptArmor material(String id) { return new ScriptArmor(id); }

    public ScriptArmor defense(int head, int chest, int legs, int feet) {
        values.putInt("helmet", Math.max(0, head));
        values.putInt("chestplate", Math.max(0, chest));
        values.putInt("leggings", Math.max(0, legs));
        values.putInt("boots", Math.max(0, feet));
        return this;
    }

    public ScriptArmor toughness(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Toughness must be finite");
        values.putFloat("toughness", Math.max(0, value));
        return this;
    }

    public ScriptArmor knockback(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Knockback resistance must be finite");
        values.putFloat("knockback", Math.max(0, value));
        return this;
    }

    public ScriptArmor layers(String... textures) {
        var rows = new ListTag();
        for (String ref : List.of(textures)) {
            rows.add(StringTag.valueOf(AdditionalSlots.requireId(ref)));
        }
        values.put("layers", rows);
        return this;
    }

    @Nullable
    public Holder<ArmorMaterial> holder() {
        int slot = AdditionalSlots.index(kind(), id);
        return slot < 0 ? null : ArmorSlots.POOL.holder(slot);
    }

    @Override public String id() { return id; }
    @Override public AdditionalSlots.Kind kind() { return AdditionalSlots.Kind.ARMOR; }
    @Override public CompoundTag encode(MinecraftServer server) { return values.copy(); }
}
