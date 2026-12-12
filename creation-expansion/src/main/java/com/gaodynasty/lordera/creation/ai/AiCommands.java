package com.gaodynasty.lordera.creation.ai;

import com.gaodynasty.lordera.creation.CreationExpansion;
import com.gaodynasty.lordera.creation.mcp.McpClientManager;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

import java.util.Locale;

@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
final class AiCommands {
    private static final String PREFIX = "message.lordera_creation.ai.";
    private static final AiChatSession SESSION = new AiChatSession();
    private static final int MAX_LINES = 40;
    private static final int MAX_CHARS = 6000;

    private AiCommands() {}

    @SubscribeEvent
    static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(CreationExpansion.MOD_ID).then(Commands.literal("ai")
                .executes(ctx -> status())
                .then(Commands.literal("clear").executes(ctx -> {
                    SESSION.clear();
                    say(text("cleared").withStyle(ChatFormatting.GRAY));
                    return 1;
                }))
                .then(Commands.literal("status").executes(ctx -> status()))
                .then(Commands.argument("message",StringArgumentType.greedyString())
                        .executes(ctx -> ask(StringArgumentType.getString(ctx,"message"))))));
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        SESSION.clear();
    }

    private static MutableComponent text(String key,Object... args) {
        return Component.translatable(PREFIX + key,args);
    }

    private static void say(Component value) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.displayClientMessage(value,false);
    }

    private static int status() {
        AiConfig config = AiConfig.get();
        SESSION.select(config);
        String key = config.resolvedApiKey();
        String model = AiClient.redact(config.resolvedModel(),key);
        say(text("status",Component.translatable(config.provider.languageKey()),model,
                text(key.isEmpty() ? "key_missing" : "key_set"),SESSION.rounds(),McpClientManager.cachedTools().size())
                .withStyle(ChatFormatting.AQUA));
        return 1;
    }

    private static int ask(String message) {
        AiConfig config = AiConfig.get();
        String question = AiClient.redact(message.strip(),config.resolvedApiKey());
        if (question.isBlank()) return status();
        var turn = SESSION.begin(config,question,text("system").getString());
        if (turn == null) {
            say(text("busy").withStyle(ChatFormatting.YELLOW));
            return 0;
        }
        say(text("question",question).withStyle(ChatFormatting.WHITE));
        say(text("waiting").withStyle(ChatFormatting.GRAY));
        var client = Minecraft.getInstance();
        AiClient.chat(config,turn.request()).whenComplete((result,error) -> client.execute(() -> {
            SESSION.select(config);
            boolean ok = error == null && result != null && result.success();
            String key = config.resolvedApiKey();
            String reply = ok ? AiClient.redact(result.reply(),key) : null;
            if (!SESSION.finish(turn,reply)) return;
            if (ok) {
                showReply(AiClient.redact(result.model(),key),result.elapsedMillis(),reply);
            } else {
                var reason = result == null ? AiClient.Failure.NETWORK : result.failure();
                String name = reason.name().toLowerCase(Locale.ROOT);
                Component detail = reason == AiClient.Failure.UNEXPECTED ? text("unexpected")
                        : Component.translatable("settings.lordera_creation.ai.error." + name,result == null ? 0 : result.status());
                say(text("failed",detail).withStyle(ChatFormatting.RED));
            }
        }));
        return 1;
    }

    private static void showReply(String model,long elapsed,String reply) {
        say(text("header",Component.literal(model).withStyle(ChatFormatting.GOLD),
                text("elapsed",elapsed).withStyle(ChatFormatting.GRAY)).withStyle(ChatFormatting.AQUA));
        int end = Math.min(MAX_CHARS,reply.length());
        if (end < reply.length() && Character.isHighSurrogate(reply.charAt(end-1))) end--;
        String[] lines = reply.substring(0,end).split("\\R",MAX_LINES+1);
        for (int i=0; i<Math.min(lines.length,MAX_LINES); i++) {
            if (!lines[i].isBlank()) say(Component.literal(lines[i]));
        }
        if (end < reply.length() || lines.length > MAX_LINES)
            say(text("truncated").withStyle(ChatFormatting.GRAY));
    }
}
