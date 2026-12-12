package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

/** Resolve at call time so reloads and world changes never reuse an old slot or registry. */
final class ContentLookup {
    private ContentLookup() {}

    static <T> @Nullable Holder<T> holder(String id, AdditionalSlots.Kind kind, SlotPool<T> pool, Registry<T> registry) {
        if (id == null) return null;
        int index = AdditionalSlots.index(kind, id);
        if (index >= 0) return pool.holder(index);
        var key = ResourceLocation.tryParse(id);
        return key == null ? null : registry.getHolder(key).orElse(null);
    }

    static <T> @Nullable ResourceKey<T> key(String id, @Nullable Holder<T> bound,
                                            ResourceKey<Registry<T>> registry) {
        if (bound != null) return bound.unwrapKey().orElse(null);
        var location = id == null ? null : ResourceLocation.tryParse(id);
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || location == null) return null;
        return server.registryAccess().registryOrThrow(registry).containsKey(location)
                ? ResourceKey.create(registry, location) : null;
    }
}
