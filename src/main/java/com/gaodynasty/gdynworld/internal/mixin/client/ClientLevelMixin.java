package com.gaodynasty.gdynworld.internal.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.CubicSampler;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 客户端脚本的氛围覆盖（{@code ClientEnv}）改天空颜色。 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(method = "setServerVerifiedBlockState", at = @At("TAIL"), require = 0)
    private void gdynworld$removed(net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState state,
                                   int flags, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        var level = (ClientLevel)(Object)this;
        if (!state.isAir() || (level.hasChunkAt(pos) && level.getBlockState(pos) == state))
            com.gaodynasty.gdynworld.internal.client.physics.BreakBurst.changed(level,pos,state.isAir());
    }

    @Unique private long[] gdynworld$skyKeys;
    @Unique private Vec3[] gdynworld$skyColors;
    @Unique private long gdynworld$skyTick;

    // 只复用同一客户端刻内的群系原色，照常按相机小数位置做高斯插值和天气、脚本合成。
    @WrapOperation(method = "getSkyColor", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/CubicSampler;gaussianSampleVec3(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gdynworld$skySamples(Vec3 point, CubicSampler.Vec3Fetcher source, Operation<Vec3> original) {
        var level = (ClientLevel) (Object) this;
        if (!GdynClientConfig.cacheSkySamples() || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()
                || level.tickRateManager().isFrozen())
            return original.call(point, source);
        long tick = level.getGameTime();
        if (gdynworld$skyColors == null) {
            gdynworld$skyColors = new Vec3[512];
            gdynworld$skyKeys = new long[512];
        }
        if (tick != gdynworld$skyTick) {
            gdynworld$skyTick = tick;
            java.util.Arrays.fill(gdynworld$skyColors, null);
        }
        CubicSampler.Vec3Fetcher cached = (x, y, z) -> {
            int index = (x & 7) << 6 | (y & 7) << 3 | (z & 7);
            if (y < -2048 || y > 2047) return source.fetch(x, y, z);
            long key = net.minecraft.core.BlockPos.asLong(x, y, z);
            Vec3 color = gdynworld$skyColors[index];
            if (color == null || gdynworld$skyKeys[index] != key) {
                color = source.fetch(x, y, z);
                gdynworld$skyColors[index] = color;
                gdynworld$skyKeys[index] = key;
            }
            return color;
        };
        return original.call(point, cached);
    }

    /** 船上的声音挪到它真正的地方。 */
    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "playSound(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZJ)V")
    private void gdynworld$aboard(double x, double y, double z, net.minecraft.sounds.SoundEvent sound, net.minecraft.sounds.SoundSource source, float volume, float pitch,
                                  boolean delay, long seed, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> vanilla) {
        Vec3 at = com.gaodynasty.gdynworld.internal.physics.space.FarZone.real((ClientLevel) (Object) this, x, y, z);
        if (at == null) vanilla.call(x, y, z, sound, source, volume, pitch, delay, seed);
        else vanilla.call(at.x, at.y, at.z, sound, source, volume, pitch, delay, seed);
    }

    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true)
    private void lordera$skyColor(Vec3 pos, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        cir.setReturnValue(com.gaodynasty.gdynworld.api.script.client.ClientEnv.sky(cir.getReturnValue()));
    }
}
