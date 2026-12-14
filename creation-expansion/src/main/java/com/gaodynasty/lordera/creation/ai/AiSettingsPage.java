package com.gaodynasty.lordera.creation.ai;

import com.gaodynasty.gdynworld.api.script.client.ClientSettings;
import com.gaodynasty.lordera.creation.CreationExpansion;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
public final class AiSettingsPage {
    private static final String PREFIX = "settings.lordera_creation.ai.";
    private static final AtomicBoolean TESTING = new AtomicBoolean();

    private AiSettingsPage() {}

    @SubscribeEvent
    static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> ClientSettings.register("lordera_creation:ai", text("title"), 20,
                page -> build(page, AiConfig.get())));
    }

    private static MutableComponent text(String name, Object... args) {
        return Component.translatable(PREFIX + name, args);
    }

    static void build(ClientSettings.Page page, AiConfig c) {
        page.section(text("section.connection"));
        page.toggle("localAgent",text("local_agent"),text("local_agent.hint"),
                () -> c.localAgent, value -> { c.localAgent=value; c.save(); });
        if (Minecraft.getInstance().player != null) {
            page.action("open_agent", ClientAgent.label("title"), text("open_agent.hint"), text("open_agent"),
                    () -> Minecraft.getInstance().tell(com.gaodynasty.lordera.creation.client.CreationWorkbench::openAgent));
        }
        page.cycle("provider", text("provider"), text("provider.hint"),
                () -> Component.translatable(c.provider.languageKey()), () -> {
                    var providers = AiProvider.values();
                    c.provider = providers[(c.provider.ordinal() + 1) % providers.length];
                    c.save();
                });
        page.text("baseUrl", text("base_url"), text("base_url.hint"), () -> c.baseUrl,
                value -> { c.baseUrl = value; c.save(); }, 256);
        page.text("model", text("model"), text("model.hint"), () -> c.model,
                value -> { c.model = value; c.save(); }, 128);
        page.text("apiKey", text("api_key"), text("api_key.hint"), () -> c.apiKey,
                value -> { c.apiKey = value; c.save(); }, 256);
        page.number("timeoutSeconds", text("timeout"), text("timeout.hint"), 10, 180, 5,
                () -> c.timeoutSeconds, value -> { c.timeoutSeconds = (int) value; c.save(); });

        page.section(text("section.generation"));
        page.number("temperature", text("temperature"), text("temperature.hint"), 0, 1.5, 0.05,
                () -> c.temperature, value -> { c.temperature = value; c.save(); });
        page.number("maxTokens", text("max_tokens"), text("max_tokens.hint"), 512, 16384, 256,
                () -> c.maxTokens, value -> { c.maxTokens = (int) value; c.save(); });
        page.number("maxAgentSteps", text("steps"), text("steps.hint"), 1, AiConfig.MAX_AGENT_STEPS, 1,
                () -> c.maxAgentSteps, value -> { c.maxAgentSteps = (int) value; c.save(); });
        page.number("maxFixRetries", text("retries"), text("retries.hint"), 0, 5, 1,
                () -> c.maxFixRetries, value -> { c.maxFixRetries = (int) value; c.save(); });

        page.section(text("section.workflow"));
        page.toggle("previewBeforeApply", text("preview"), text("preview.hint"),
                () -> c.previewBeforeApply, value -> { c.previewBeforeApply = value; c.save(); });
        page.toggle("includeApiContext", text("context"), text("context.hint"),
                () -> c.includeApiContext, value -> { c.includeApiContext = value; c.save(); });

        page.section(text("section.diagnostics"));
        page.action("test_connection", text("test"), text("test.hint"), text("test.button"), () -> test(c));
        page.action("show_config_path", text("path"), text("path.hint"), text("path.button"), () -> {
            String path = c.path().toString();
            chat(text("path.message", Component.literal(path).withStyle(style -> style
                    .withColor(ChatFormatting.AQUA).withUnderlined(true)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, path))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, text("path.copy"))))));
        });
    }

    private static void chat(Component message) {
        Minecraft.getInstance().gui.getChat().addMessage(message);
    }

    private static void test(AiConfig config) {
        if (!TESTING.compareAndSet(false, true)) return;
        chat(text("testing").withStyle(ChatFormatting.GRAY));
        AiClient.testConnection(config).whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            TESTING.set(false);
            if (error == null && result.success()) {
                chat(text("success", Component.translatable(result.provider().languageKey()),
                        result.model(), result.elapsedMillis()).withStyle(ChatFormatting.GREEN));
                return;
            }
            var reason = error == null ? result.failure() : AiClient.Failure.NETWORK;
            var detail = text("error." + reason.name().toLowerCase(Locale.ROOT), error == null ? result.status() : 0);
            chat(text("failed", detail).withStyle(ChatFormatting.RED));
        }));
    }
}
