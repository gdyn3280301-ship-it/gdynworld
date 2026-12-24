package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.physics.ClientFlow;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** 粒子被气流带着走。碰撞、阻力还是原版的。 */
@Mixin(Particle.class)
public abstract class ParticleFlowMixin {
    @Shadow protected double x;
    @Shadow protected double y;
    @Shadow protected double z;

    @WrapMethod(method = "move(DDD)V")
    private void gdynworld$blown(double dx, double dy, double dz, Operation<Void> original) {
        if (ClientFlow.still()) {
            original.call(dx, dy, dz);
            return;
        }
        double[] v = ClientFlow.flow(x, y, z);
        original.call(dx + v[0] * 0.04, dy + v[1] * 0.04, dz + v[2] * 0.04);
    }
}
