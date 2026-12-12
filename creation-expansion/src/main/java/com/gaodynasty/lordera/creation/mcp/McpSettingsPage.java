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
        });
        page.number("serverPort",text("port"),text("port.hint"),1024,65535,1,() -> c.serverPort,value -> {
            int port = Math.clamp((int)value,1024,65535);
            if (port == c.serverPort) return;
            c.serverPort = port;
            c.save();
            if (c.serverEnabled) restart(c);
        });
        page.toggle("allowRunCommand",text("command"),text("command.hint"),() -> c.allowRunCommand,
                value -> { c.allowRunCommand = value; c.save(); });
        page.action("copy_server_config",text("copy"),text("copy.hint"),text("copy.button"),() -> {
            Minecraft.getInstance().keyboardHandler.setClipboard(c.clipboardJson());
            chat(text("copied"));
        });
        page.action("regenerate_token",text("rotate"),text("rotate.hint"),text("rotate.button"),() -> {
            c.regenerate();
            if (c.serverEnabled) restart(c);
            chat(text("rotated"));
        });

        page.section(text("section.client"));
        page.action("refresh_clients",text("refresh"),text("refresh.hint"),text("refresh.button"),() -> {
            if (refreshing) return;
            refreshing = true;
            McpClientManager.refreshAll(c).whenComplete((summary,error) -> Minecraft.getInstance().execute(() -> {
                refreshing = false;
                if (error != null) chat(text("error.config").withStyle(ChatFormatting.RED));
                else chat(text("summary",summary.succeeded(),summary.failed(),summary.totalTools()));
            }));
        });
        page.action("show_mcp_config_path",text("path"),text("path.hint"),text("path.button"),() -> {
            String path = c.path().toString();
            chat(text("path.message", Component.literal(path).withStyle(style -> style.withColor(ChatFormatting.AQUA)
                    .withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD,path)))));
        });
    }

    private static void restart(McpConfig c) {
        if (!LocalMcpServer.restart(c,new McpTools(c,FMLPaths.GAMEDIR.get()))) {
            c.serverEnabled = false;
            c.save();
            chat(text("error.bind",c.serverPort).withStyle(ChatFormatting.RED));
        }
    }
}
