package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.sound.SoundSlots;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.sounds.SoundEvent;
import org.jetbrains.annotations.Nullable;

/** A registered sound event backed by the existing external Ogg sound player. */
public final class ScriptSounds implements AdditionalSlots.Definition {
    private final String id;
    private final String sound;
    private String subtitle = "";

    private ScriptSounds(String id, String sound) {
        this.id = AdditionalSlots.requireId(id);
        this.sound = AdditionalSlots.requireId(sound);
        if (!Sounds.external(sound)) {
            throw new IllegalArgumentException("A script sound slot needs an external server:sounds asset");
        }
    }

    public static ScriptSounds define(String id, String sound) { return new ScriptSounds(id, sound); }
    public ScriptSounds subtitle(String key) { subtitle = key; return this; }

    @Nullable
    public Holder<SoundEvent> holder() {
        int index = AdditionalSlots.index(kind(), id);
        return index < 0 ? null : SoundSlots.POOL.holder(index);
    }

    @Override public String id() { return id; }
    @Override public AdditionalSlots.Kind kind() { return AdditionalSlots.Kind.SOUND; }

    @Override
    public CompoundTag encode(MinecraftServer server) {
        var tag = new CompoundTag();
        tag.putString("sound", sound);
        tag.putString("subtitle", subtitle);
        return tag;
    }
}
