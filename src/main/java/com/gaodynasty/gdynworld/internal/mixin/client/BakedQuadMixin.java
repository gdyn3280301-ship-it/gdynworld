package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.renderer.block.model.BakedQuad;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.lang.ref.WeakReference;
import java.util.Arrays;

@Mixin(BakedQuad.class)
abstract class BakedQuadMixin {
    @Unique private static final ThreadLocal<WeakReference<int[]>[]> gdynworld$pool =
            ThreadLocal.withInitial(() -> new WeakReference[4096]);

    @ModifyVariable(method = "<init>([IILnet/minecraft/core/Direction;Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;ZZ)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private static int[] gdynworld$reuse(int[] data) {
        if (!GdynClientConfig.compactQuads() || data == null || data.length != 32) return data;
        var pool = gdynworld$pool.get();
        int slot = Arrays.hashCode(data) & (pool.length - 1);
        var ref = pool[slot];
        int[] old = ref == null ? null : ref.get();
        if (Arrays.equals(data, old)) return old;
        pool[slot] = new WeakReference<>(data);
        return data;
    }
}
