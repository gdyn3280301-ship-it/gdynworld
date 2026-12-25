package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.reload.QuietReload;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.minecraft.util.Unit;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** 进了主菜单以后换资源走后台（{@link QuietReload}）：换执行的线程池，不摆全屏画面。 */
@Mixin(Minecraft.class)
public abstract class MinecraftReloadMixin {
    private static final String RELOAD = "reloadResourcePacks(ZLnet/minecraft/client/Minecraft$GameLoadCookie;)Ljava/util/concurrent/CompletableFuture;";

    @Inject(method = RELOAD, at = @At("HEAD"), cancellable = true)
    private void gdynworld$wait(CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        if (QuietReload.running()) cir.setReturnValue(QuietReload.again());
    }

    @WrapOperation(method = RELOAD, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/ReloadableResourceManager;createReload(Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Ljava/util/List;)Lnet/minecraft/server/packs/resources/ReloadInstance;"))
    private ReloadInstance gdynworld$workers(ReloadableResourceManager manager, Executor background, Executor game, CompletableFuture<Unit> after, List<PackResources> packs,
                                             Operation<ReloadInstance> vanilla, @Local(argsOnly = true) boolean recovering, @Share("quiet") LocalBooleanRef quiet) {
        quiet.set(QuietReload.fits(recovering));
        return vanilla.call(manager, quiet.get() ? QuietReload.workers() : background, game, after, packs);
    }

    @WrapOperation(method = RELOAD, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;setOverlay(Lnet/minecraft/client/gui/screens/Overlay;)V"))
    private void gdynworld$quiet(Minecraft mc, Overlay overlay, Operation<Void> vanilla, @Share("quiet") LocalBooleanRef quiet) {
        if (quiet.get() && overlay instanceof LoadingOverlay o) QuietReload.take(o);
        else vanilla.call(mc, overlay);
    }
}
