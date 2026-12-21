package com.gaodynasty.lordera.creation.mcp;

import com.gaodynasty.gdynworld.api.script.client.ClientSettings;
import com.gaodynasty.lordera.creation.CreationExpansion;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.ChatFormatting;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
public final class McpSettingsPage {
    private static boolean refreshing;
    private McpSettingsPage() {}

    @SubscribeEvent
    static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            var config = McpConfig.get();
            ClientSettings.register("lordera_creation:mcp", text("title"),25,page -> build(page,config));
            if (config.serverEnabled) restart(config);
        });
    }

    @SubscribeEvent
    static void shutdown(GameShuttingDownEvent event) {
        LocalMcpServer.stop();
        McpClientManager.close();
    }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable(McpText.PREFIX + key,args);
    }

    private static void chat(Component message) {
        Minecraft.getInstance().gui.getChat().addMessage(message);
    }

    static void build(ClientSettings.Page page,McpConfig c) {
        page.section(text("section.server"));
        page.toggle("serverEnabled",text("enabled"),text("enabled.hint"),() -> c.serverEnabled, value -> {
            c.serverEnabled = value;
            c.save();
            restart(c);
        }).withHelp(text("enabled.hint"));
        page.text("serverPort",text("port"),text("port.hint"),
                () -> c.serverPort <= 0 ? (c.activePort > 0 ? Integer.toString(c.activePort) : "0") : Integer.toString(c.serverPort),
                value -> {
            String trimmed = value == null ? "" : value.trim();
            if (trimmed.isEmpty() || trimmed.equals("0")) {
                if (c.serverPort == 0) return;
                c.serverPort = 0;
                c.save();
                if (c.serverEnabled) restart(c);
                ClientSettings.toast(text("port.auto", c.effectivePort()));
                return;
            }
            if (!trimmed.matches("\\d{4,5}")) return;
            int parsed = Integer.parseInt(trimmed);
            if (parsed < 1024 || parsed > 65535 || parsed == c.serverPort) return;
            c.serverPort = parsed;
            c.save();
            if (c.serverEnabled) restart(c);
            ClientSettings.toast(text("port.saved", c.effectivePort()));
        }, 5);
        page.toggle("allowRunCommand",text("command"),text("command.hint"),() -> c.allowRunCommand,
                value -> { c.allowRunCommand = value; c.save(); }).withHelp(text("command.hint"));
        page.action("copy_server_config",text("copy"),text("copy.hint"),text("copy.button"),() -> {
            if (c.activePort <= 0) {
                c.serverEnabled = true;
                c.save();
                restart(c);
                if (c.activePort <= 0) return;
            }
            Minecraft.getInstance().keyboardHandler.setClipboard(c.clipboardJson());
            ClientSettings.toast(text("copied.toast"));
            chat(text("copied"));
        }).withHelp(text("copy.hint"));
        page.action("copy_agent_guide",text("guide"),text("guide.hint"),text("guide.button"),() -> {
            if (c.activePort <= 0) {
                c.serverEnabled = true;
                c.save();
                restart(c);
                if (c.activePort <= 0) return;
            }
            Minecraft.getInstance().keyboardHandler.setClipboard(c.agentGuideText());
            ClientSettings.toast(text("guide.copied.toast"));
            chat(text("guide.copied"));
        }).withHelp(text("guide.hint"));
        page.action("regenerate_token",text("rotate"),text("rotate.hint"),text("rotate.button"),() -> {
            c.regenerate();
            if (c.serverEnabled) restart(c);
            ClientSettings.toast(text("rotated.toast"));
            chat(text("rotated"));
        });

        page.section(text("section.client"));
        page.action("refresh_clients",text("refresh"),text("refresh.hint"),text("refresh.button"),() -> {
            if (refreshing) return;
            refreshing = true;
            McpClientManager.refreshAll(c).whenComplete((summary,error) -> Minecraft.getInstance().execute(() -> {
                refreshing = false;
                if (error != null) {
                    ClientSettings.toast(text("error.config"), true);
                    chat(text("error.config").withStyle(ChatFormatting.RED));
                } else {
                    var msg = text("summary",summary.succeeded(),summary.failed(),summary.totalTools());
                    ClientSettings.toast(msg);
                    chat(msg);
                }
            }));
        }).withHelp(text("refresh.hint"));
        page.action("show_mcp_config_path",text("path"),text("path.hint"),text("path.button"),() -> {
            String path = c.path().toString();
            Minecraft.getInstance().keyboardHandler.setClipboard(path);
            ClientSettings.toast(text("path.copied"));
            chat(text("path.message", Component.literal(path).withStyle(style -> style.withColor(ChatFormatting.AQUA)
                    .withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD,path)))));
        });
    }

    private static void restart(McpConfig c) {
        int requested = c.serverPort == 0 ? c.lastAutoPort : c.serverPort;
        if (!LocalMcpServer.restart(c,new McpTools(c,FMLPaths.GAMEDIR.get()))) {
            c.serverEnabled = false;
            c.save();
            ClientSettings.toast(text("error.bind", requested), true);
            chat(text("error.bind", requested).withStyle(ChatFormatting.RED));
        } else if (c.serverEnabled && requested > 0 && c.activePort != requested) {
            var msg = text("port.fallback", requested, c.activePort);
            ClientSettings.toast(msg);
            chat(msg.withStyle(ChatFormatting.YELLOW));
        } else if (c.serverEnabled) {
            ClientSettings.toast(text("started", c.activePort));
        }
    }
}
