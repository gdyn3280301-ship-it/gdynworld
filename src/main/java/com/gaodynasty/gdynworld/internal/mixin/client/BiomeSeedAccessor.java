package com.gaodynasty.gdynworld.internal.mixin.client;

import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 服务器发来的世界种子哈希：远景存盘时用它分开同一个地址下的不同世界。 */
@Mixin(BiomeManager.class)
public interface BiomeSeedAccessor {
    @Accessor("biomeZoomSeed")
    long gdynworld$seed();
}
