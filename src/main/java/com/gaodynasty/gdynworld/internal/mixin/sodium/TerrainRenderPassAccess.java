package com.gaodynasty.gdynworld.internal.mixin.sodium;

import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = TerrainRenderPass.class, remap = false)
public interface TerrainRenderPassAccess {
    @Accessor("renderType")
    RenderType gdyn$renderType();
}
