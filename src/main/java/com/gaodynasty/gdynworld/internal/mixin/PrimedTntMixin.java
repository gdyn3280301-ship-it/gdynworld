package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.world.entity.item.PrimedTnt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** 原版 TNT 的威力改成服务端设置里的值（默认 3.0，原版 4.0）；爆炸流程、伤害、破坏规则都还是原版的。 */
@Mixin(PrimedTnt.class)
public abstract class PrimedTntMixin {
    @ModifyConstant(method = "explode", constant = @Constant(floatValue = 4.0F))
    private float gdynworld$tntPower(float vanilla) {
        return (float) GdynServerConfig.tntPower();
    }
}
