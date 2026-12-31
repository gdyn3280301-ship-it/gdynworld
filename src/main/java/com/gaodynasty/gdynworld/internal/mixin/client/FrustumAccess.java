package com.gaodynasty.gdynworld.internal.mixin.client;

import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Frustum.class)
public interface FrustumAccess {
    @Invoker("cubeInFrustum")
    boolean gdynworld$visible(double minX, double minY, double minZ, double maxX, double maxY, double maxZ);
}
