package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.chunk.ChunkConfig;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 一格一格算地形时，同一列里前两步插值的结果都一样，记着就行。算式和原版相同，结果逐位一样。 */
@Mixin(targets = "net.minecraft.world.level.levelgen.NoiseChunk$NoiseInterpolator")
public abstract class NoiseInterpolatorMixin {
    @Unique private double gdynworld$x = Double.NaN, gdynworld$y, gdynworld$near, gdynworld$far;

    @Inject(method = "selectCellYZ", at = @At("HEAD"))
    private void gdynworld$cell(CallbackInfo ci) {
        gdynworld$x = Double.NaN;
    }

    @Redirect(method = "compute", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;lerp3(DDDDDDDDDDD)D"))
    private double gdynworld$lerp(double x, double y, double z, double a, double b, double c, double d, double e, double f, double g, double h) {
        if (!ChunkConfig.noise()) return Mth.lerp3(x, y, z, a, b, c, d, e, f, g, h);
        if (x != gdynworld$x || y != gdynworld$y) {
            gdynworld$x = x;
            gdynworld$y = y;
            gdynworld$near = Mth.lerp2(x, y, a, b, c, d);
            gdynworld$far = Mth.lerp2(x, y, e, f, g, h);
        }
        return Mth.lerp(z, gdynworld$near, gdynworld$far);
    }
}
