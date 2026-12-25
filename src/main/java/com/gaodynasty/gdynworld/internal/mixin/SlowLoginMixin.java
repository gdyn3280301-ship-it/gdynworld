package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(ServerLoginPacketListenerImpl.class)
abstract class SlowLoginMixin {
    @ModifyConstant(method = "tick", constant = @Constant(intValue = 600))
    private int gdynworld$patience(int vanilla) { return Math.max(vanilla, GdynServerConfig.timeout() * 20); }
}
