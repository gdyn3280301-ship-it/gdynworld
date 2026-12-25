package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 一堆经验球并成一个大的，总数不变。原版只合并数值一样、编号又凑巧的，成堆时几乎不合。零星几个照原版。 */
@Mixin(ExperienceOrb.class)
abstract class ExperienceOrbMixin extends Entity {
    /** 两格内有这么多才算一堆；存档里一个球的数值最多三万多。 */
    @Unique private static final int GDYNWORLD$HEAP = 12, GDYNWORLD$MOST = 32000;

    @Shadow public int value;
    @Shadow private int count;
    @Shadow private int age;

    private ExperienceOrbMixin(EntityType<?> type, Level level) { super(type, level); }

    @Inject(method = "scanForEntities", at = @At("TAIL"))
    private void gdynworld$heap(CallbackInfo ci) {
        if (!(level() instanceof ServerLevel level) || isRemoved() || !GdynServerConfig.mergeHeaps()) return;
        var near = level.getEntitiesOfClass(ExperienceOrb.class, getBoundingBox().inflate(2), o -> !o.isRemoved());
        if (near.size() < GDYNWORLD$HEAP) return;
        long total = 0;
        int young = age;
        for (var orb : near) {
            var o = (ExperienceOrbMixin) (Object) orb;
            long worth = (long) o.value * o.count;
            if (total + worth > GDYNWORLD$MOST) continue;
            total += worth;
            young = Math.min(young, o.age);
            orb.discard();
        }
        if (total == 0) return;
        // 数值只在生成时告诉客户端，所以换一个新的，大小才对
        var one = new ExperienceOrb(level, getX(), getY(), getZ(), (int) total);
        one.setDeltaMovement(getDeltaMovement());
        ((ExperienceOrbMixin) (Object) one).age = young;
        level.addFreshEntity(one);
    }
}
