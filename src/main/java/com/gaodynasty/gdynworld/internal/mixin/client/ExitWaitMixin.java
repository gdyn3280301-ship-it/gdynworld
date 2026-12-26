package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.WorldExit;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class ExitWaitMixin {
    @Unique private boolean gdynworld$async;

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V", at = @At("HEAD"))
    private void gdynworld$start(Screen next, boolean keep, CallbackInfo ci) {
        Minecraft mc = (Minecraft)(Object)this;
        gdynworld$async = !keep && mc.screen instanceof PauseScreen && mc.isRunning()
                && mc.getSingleplayerServer() != null && !mc.getSingleplayerServer().isPublished()
                && GdynClientConfig.lightQuit() && !WorldExit.pending();
    }

    @WrapOperation(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/server/IntegratedServer;isShutdown()Z"))
    private boolean gdynworld$handoff(IntegratedServer server, Operation<Boolean> original) {
        if (!gdynworld$async) return original.call(server);
        if (original.call(server)) return true;
        gdynworld$async = false;
        WorldExit.begin(server);
        return true;
    }

    @WrapOperation(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V",
            at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/registries/RegistryManager;revertToFrozen()V", remap = false))
    private void gdynworld$registries(Operation<Void> original) {
        if (WorldExit.pending()) WorldExit.deferRegistryRestore();
        else original.call();
    }

    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
    private Screen gdynworld$queue(Screen screen) { return WorldExit.route(screen); }

    @Inject(method = "runTick", at = @At("HEAD"))
    private void gdynworld$poll(boolean render, CallbackInfo ci) {
        WorldExit.poll((Minecraft)(Object)this);
    }

    @Inject(method = "destroy", at = @At("HEAD"))
    private void gdynworld$join(CallbackInfo ci) { WorldExit.await((Minecraft)(Object)this); }
}
