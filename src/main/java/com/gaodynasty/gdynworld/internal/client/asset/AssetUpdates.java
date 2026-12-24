package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * 外置素材热更新的提示和客户端命令 {@code /lordera_client assets reload [purge]}。
 * 服务端换了本客户端用过的素材，等新内容真正加载好后弹一个系统提示；一秒内的合并成一条。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
final class AssetUpdates {
    private static final SystemToast.SystemToastId TOAST = new SystemToast.SystemToastId(4000L);
    /** 合并窗口（毫秒）。 */
    private static final long BATCH = 1000L;
    /** 提示里最多列几个名字。 */
    private static final int LIST = 3;

    private static final List<String> READY = new ArrayList<>();
    private static long firstReady;
    private static int ticks;

    private AssetUpdates() {}

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        if (++ticks % 5 != 0) {
            return;
        }
        var ready = ClientAssets.pollUpdates();
        if (!ready.isEmpty()) {
            if (READY.isEmpty()) {
                firstReady = net.minecraft.Util.getMillis();
            }
            for (String p : ready) {
                if (!READY.contains(p)) {
                    READY.add(p);
                }
            }
        }
        if (!READY.isEmpty() && net.minecraft.Util.getMillis() - firstReady >= BATCH) {
            flush();
        }
    }

    private static void flush() {
        List<String> paths = List.copyOf(READY);
        READY.clear();
        var mc = Minecraft.getInstance();
        if (!GdynClientConfig.assetNotices() || mc.level == null) {
            return;
        }
        Component message;
        if (paths.size() == 1) {
            message = Component.literal(paths.get(0));
        } else {
            String names = String.join(", ", paths.subList(0, Math.min(LIST, paths.size())))
                    + (paths.size() > LIST ? ", …" : "");
            message = Component.translatable("toast.gdynworld.asset_updated.many", paths.size(), names);
        }
        mc.getToasts().addToast(SystemToast.multiline(mc, TOAST,
                Component.translatable("toast.gdynworld.asset_updated"), message));
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        READY.clear();
        com.gaodynasty.gdynworld.internal.client.uikit.world.WorldUiPanel.closeAll();
    }

    @SubscribeEvent
    static void commands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera_client")
                .then(Commands.literal("assets")
                        .then(Commands.literal("reload")
                                .executes(c -> reload(false))
                                .then(Commands.literal("purge").executes(c -> reload(true)))))
                .then(Commands.literal("ui")
                        .then(Commands.literal("gallery").executes(c -> show(com.gaodynasty.gdynworld.internal.client.uikit.debug.UiGalleryView::new)))
                        .then(Commands.literal("widgets").executes(c -> show(com.gaodynasty.gdynworld.internal.client.uikit.debug.WidgetGalleryView::new)))
                        .then(Commands.literal("editor").executes(c -> show(com.gaodynasty.gdynworld.internal.client.uikit.debug.VisualUiEditorView::new)))
                        .then(Commands.literal("graph").executes(c -> show(com.gaodynasty.gdynworld.internal.client.uikit.debug.BehaviorTreeGraphDemoView::new)))));
    }

    /** 聊天框关掉以后再开，不然刚打开就被它一起关了。 */
    private static int show(java.util.function.Supplier<com.gaodynasty.gdynworld.api.ui.View> view) {
        Minecraft.getInstance().tell(() -> com.gaodynasty.gdynworld.api.ui.Ui.open(view.get()));
        return 1;
    }

    private static int reload(boolean purge) {
        var mc = Minecraft.getInstance();
        int cleared = ClientAssets.forceReload();
        READY.clear();
        if (!purge) {
            say(Component.translatable("message.gdynworld.asset.reload", cleared));
            return cleared;
        }
        ClientAssets.purgeCache().whenCompleteAsync((removed, error) ->
                say(Component.translatable("message.gdynworld.asset.reload_purge", cleared, removed == null ? 0 : removed)), mc);
        return cleared;
    }

    private static void say(Component text) {
        var mc = Minecraft.getInstance();
        if (mc.gui != null) {
            mc.gui.getChat().addMessage(text.copy().withStyle(ChatFormatting.GRAY));
        }
    }
}
