package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.save.SaveSpread;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 到点的自动存档分到很多刻里做，见 {@link SaveSpread}。 */
@Mixin(MinecraftServer.class)
public abstract class AutosaveMixin {
    @WrapOperation(method = "tickServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;saveEverything(ZZZ)Z"))
    private boolean gdynworld$periodic(MinecraftServer self, boolean quiet, boolean flush, boolean forced, Operation<Boolean> vanilla) {
        boolean[] done = {false};
        SaveSpread.periodic(() -> done[0] = vanilla.call(self, quiet, flush, forced));
        return done[0];
    }
}
