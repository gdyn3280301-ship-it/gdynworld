package com.gaodynasty.gdynworld.internal.mixin.client;

import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;

// Veil injects a generated callback with a non-stable name. GdynMixinPlugin
// checks the merged callback's bytecode before adding the block-member guard.
@Mixin(value = ShaderInstance.class, priority = 800)
abstract class VeilUniformMixin {}
