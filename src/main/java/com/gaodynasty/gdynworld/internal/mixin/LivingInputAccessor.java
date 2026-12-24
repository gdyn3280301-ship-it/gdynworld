package com.gaodynasty.gdynworld.internal.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LivingEntity.class)
public interface LivingInputAccessor {
    @Accessor("jumping") boolean gdynworld$jumping();
}
