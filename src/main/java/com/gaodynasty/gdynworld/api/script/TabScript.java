package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.tab.TabSlots;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.CreativeModeTab;
import org.jetbrains.annotations.Nullable;

public abstract class TabScript extends ScriptBase {
    public abstract String id();
    public void configure(ScriptTabs def) {}

    public static @Nullable CreativeModeTab tabOf(String id) {
        var holder = ContentLookup.holder(id, AdditionalSlots.Kind.TAB, TabSlots.POOL, BuiltInRegistries.CREATIVE_MODE_TAB);
        return holder == null ? null : holder.value();
    }
}
