package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.sound.SoundSlots;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import org.jetbrains.annotations.Nullable;

public abstract class SoundScript extends ScriptBase {
    public abstract String id();
    public abstract String source();
    public void configure(ScriptSounds def) {}

    public static @Nullable SoundEvent soundOf(String id) {
        var holder = ContentLookup.holder(id, AdditionalSlots.Kind.SOUND, SoundSlots.POOL, BuiltInRegistries.SOUND_EVENT);
        return holder == null ? null : holder.value();
    }
}
