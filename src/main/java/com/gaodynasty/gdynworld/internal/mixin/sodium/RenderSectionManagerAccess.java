package com.gaodynasty.gdynworld.internal.mixin.sodium;

import it.unimi.dsi.fastutil.longs.Long2ReferenceMap;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = RenderSectionManager.class, remap = false)
public interface RenderSectionManagerAccess {
    @Accessor("sectionByPosition")
    Long2ReferenceMap<RenderSection> gdyn$sections();

    @Accessor("chunkRenderer")
    ChunkRenderer gdyn$renderer();
}
