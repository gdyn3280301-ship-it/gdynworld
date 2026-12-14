package com.gaodynasty.lordera.creation.ai;

import com.gaodynasty.gdynworld.api.script.ServerSettings;
import com.gaodynasty.lordera.creation.CreationExpansion;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

import java.util.Arrays;

import static com.gaodynasty.lordera.creation.ai.ServerAiConfig.get;

/** Common setup runs on both the dedicated server and the integrated server's physical client. */
@EventBusSubscriber(modid = CreationExpansion.MOD_ID)
public final class ServerAiSettingsPage {
    private static final String ID = "lordera_creation:ai";
    private static final String KEY = ID + ".";
    private ServerAiSettingsPage() {}

    @SubscribeEvent
    static void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(ServerAiSettingsPage::register);
    }

    private static Component text(String name) {
        return Component.translatable("settings.lordera_creation.ai.server." + name);
    }

    static void register() {
        ServerSettings.registerPage(ID, Component.translatable("settings.lordera_creation.ai.title"), 20, page -> {
            var service = text("section.service");
            var generation = text("section.generation");
            page.saveWith(ServerAiConfig::save);
            page.intField(KEY+"dailyRequests",generation,text("daily_requests"),text("daily_requests.hint"),
                    1,10000,1,false,s->get(s).dailyRequests,(s,v)->get(s).dailyRequests=v);
            page.intField(KEY+"dailyPlayerTokens",generation,text("daily_player"),text("daily_player.hint"),
                    1000,100000000,1000,false,s->get(s).dailyPlayerTokens,(s,v)->get(s).dailyPlayerTokens=v);
            page.intField(KEY+"dailyServerTokens",generation,text("daily_server"),text("daily_server.hint"),
                    1000,1000000000,10000,false,s->get(s).dailyServerTokens,(s,v)->get(s).dailyServerTokens=v);
            page.boolField(KEY + "enabled", service, text("enabled"), text("enabled.hint"), false,
                    s -> get(s).enabled, (s,v) -> get(s).enabled = v);
            page.enumField(KEY + "provider", service, text("provider"), text("provider.hint"),
                    Arrays.stream(AiProvider.values()).map(Enum::name).toList(), false,
                    s -> get(s).provider.name(), (s,v) -> get(s).provider = AiProvider.valueOf(v));
            page.stringField(KEY + "baseUrl", service, text("base_url"), text("base_url.hint"), 256, false,
                    s -> get(s).baseUrl, (s,v) -> get(s).baseUrl = v);
            page.stringField(KEY + "model", service, text("model"), text("model.hint"), 128, false,
                    s -> get(s).model, (s,v) -> get(s).model = v);
            // Observe the original reference, never the resolved environment secret.
            page.secretField(KEY + "apiKey", service, text("api_key"), text("api_key.hint"), 256, false,
                    s -> get(s).apiKey, (s,v) -> get(s).apiKey = v);
            page.intField(KEY + "timeoutSeconds", service, text("timeout"), text("timeout.hint"),
                    10, 180, 5, false, s -> get(s).timeoutSeconds, (s,v) -> get(s).timeoutSeconds = v);
            page.doubleField(KEY + "temperature", generation, text("temperature"), text("temperature.hint"),
                    0, 1.5, 0.05, false, s -> get(s).temperature, (s,v) -> get(s).temperature = v);
            page.intField(KEY + "maxTokens", generation, text("max_tokens"), text("max_tokens.hint"),
                    512, 16384, 256, false, s -> get(s).maxTokens, (s,v) -> get(s).maxTokens = v);
            page.intField(KEY + "maxRequestsPerMinute", generation, text("rpm"), text("rpm.hint"),
                    1, 120, 1, false, s -> get(s).maxRequestsPerMinute, (s,v) -> get(s).maxRequestsPerMinute = v);
        });
    }
}
