package com.gaodynasty.gdynworld.internal.client.reload;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Notices;
import com.gaodynasty.gdynworld.api.script.client.ClientNotices;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.resources.SimpleReloadInstance;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;

/**
 * 换资源不弹全屏（在世界里、在主菜单都一样）：准备都在低优先级的几个后台线程里做，这段时间照常玩，用的是旧的贴图和模型；
 * 都准备好了，在两帧之间一口气换上去（只有这一下会停顿）。流程还是原版的，只是不把 {@link LoadingOverlay} 摆出来，
 * 它收尾要做的由这里替它做。启动游戏、换资源失败后的恢复照旧走原版画面。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class QuietReload {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static @Nullable LoadingOverlay now;
    /** 换到一半又有人要换：都等这一次，做完再来一遍。 */
    private static @Nullable CompletableFuture<Void> again;
    private static long started;
    private static double lastSeconds, lastPause;

    private QuietReload() {}

    public static boolean running() { return now != null; }

    /** 上一次一共多少秒、换上去那一下停了多少毫秒。 */
    public static double lastSeconds() { return lastSeconds; }
    public static double lastPause() { return lastPause; }

    /** 这一次走不走后台。 */
    public static boolean fits(boolean recovering) {
        var mc = Minecraft.getInstance();
        return !recovering && now == null && mc.isGameLoadFinished() && mc.getOverlay() == null && GdynClientConfig.quietReload();
    }

    public static CompletableFuture<Void> again() {
        return again == null ? again = new CompletableFuture<>() : again;
    }

    public static void take(LoadingOverlay overlay) {
        now = overlay;
        started = System.nanoTime();
    }

    /** 用一半的核，优先级低一点，把画面让出来。等着别的任务时线程池会自己补人，不会互相等死。 */
    public static Executor workers() {
        return Pool.IT;
    }

    private static final class Pool {
        static final ForkJoinPool IT = new ForkJoinPool(Math.max(1, Runtime.getRuntime().availableProcessors() / 2), pool -> {
            ForkJoinWorkerThread t = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
            t.setName("Lord Era reload " + t.getPoolIndex());
            t.setPriority(Thread.NORM_PRIORITY - 1);
            t.setContextClassLoader(QuietReload.class.getClassLoader());
            t.setDaemon(true);
            return t;
        }, (t, e) -> LOGGER.error("Uncaught exception while reloading resources", e), true);
    }

    @SubscribeEvent
    static void frame(RenderFrameEvent.Pre event) {
        LoadingOverlay o = now;
        if (o == null) return;
        var mc = Minecraft.getInstance();
        ClientNotices.busy(Notices.RESOURCES, Component.translatable("message.gdynworld.reloading"), o.reload.getActualProgress());
        if (!o.reload.isDone()) {
            if (!(o.reload instanceof SimpleReloadInstance<?> s) || !s.allPreparations.isDone()) return;
            // 换到一半不能画：贴图已经是新的，区块里存的还是旧位置
            long t = System.nanoTime();
            mc.managedBlock(() -> {
                RenderSystem.replayQueue();   // 贴图那一步排在这个队列里，平时画完一帧才轮到
                return o.reload.isDone();
            });
            lastPause = (System.nanoTime() - t) / 1e6;
        }
        now = null;
        AtlasUpload.drop();
        try {
            o.reload.checkExceptions();
            o.onFinish.accept(Optional.empty());
        } catch (Throwable t) {
            o.onFinish.accept(Optional.of(t));
        }
        if (mc.screen != null) mc.screen.resize(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        lastSeconds = (System.nanoTime() - started) / 1e9;
        LOGGER.info("Resources reloaded in the background in {} s, the game stopped for {} ms", String.format("%.1f", lastSeconds), Math.round(lastPause));
        ClientNotices.done(Notices.RESOURCES);
        var more = again;
        again = null;
        if (more != null) mc.reloadResourcePacks().whenComplete((v, e) -> more.complete(null));
    }
}
