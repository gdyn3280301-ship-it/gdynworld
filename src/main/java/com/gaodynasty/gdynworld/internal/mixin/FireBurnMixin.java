package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.internal.physics.heat.HeatStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 开了燃烧规则：火不会一下子把方块变没，只是把它烤热，烧不烧、什么时候烧完看温度。 */
@Mixin(FireBlock.class)
public abstract class FireBurnMixin {
    @Inject(method = "checkBurnOut", at = @At("HEAD"), cancellable = true)
    private void gdynworld$heat(Level level, BlockPos pos, int chance, RandomSource random, int age, Direction face, CallbackInfo ci) {
        if (!(level instanceof ServerLevel s) || !PhysicsRule.HEAT.on() || !PhysicsRule.FIRE.on()) return;
        ci.cancel();
        if (level.getBlockState(pos).getFlammability(level, pos, face) > 0) HeatStore.add(s, pos, 300);
    }
}
