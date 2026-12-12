package com.gaodynasty.gdynworld.internal.slot.sound;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SoundSlots {
    public static final DeferredRegister<SoundEvent> REGISTER = DeferredRegister.create(Registries.SOUND_EVENT, GdynWorld.MOD_ID);
    public static final SlotPool<SoundEvent> POOL = SlotPool.create(REGISTER, "sound_event", "sound_slot_", 64, index ->
            SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "sound_slot_" + index)));

    private SoundSlots() {}

    public static CompoundTag binding(ResourceLocation event) {
        if (event.getNamespace().equals(GdynWorld.MOD_ID) && event.getPath().startsWith(POOL.prefix)) {
            try {
                int index = Integer.parseInt(event.getPath().substring(POOL.prefix.length()));
                if (index >= 0 && index < POOL.size()) {
                    return AdditionalSlots.data(AdditionalSlots.Kind.SOUND, index);
                }
            } catch (NumberFormatException ignored) {
                // Not a generated sound event.
            }
        }
        return new CompoundTag();
    }
}
