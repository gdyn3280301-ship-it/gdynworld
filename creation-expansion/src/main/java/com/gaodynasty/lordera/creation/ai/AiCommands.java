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


@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
final class AiCommands {
    private static final String PREFIX = "message.lordera_creation.ai.";

    private static final int MAX_LINES = 40;
    private static final int MAX_CHARS = 6000;

    private AiCommands() {}

    @SubscribeEvent
    static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(CreationExpansion.MOD_ID).then(Commands.literal("ai")
                .then(Commands.literal("queue").executes(ctx -> ClientAgent.review("queue",java.util.UUID.randomUUID())))
                .then(Commands.literal("review").then(Commands.argument("ticket",net.minecraft.commands.arguments.UuidArgument.uuid())
                        .executes(ctx -> ClientAgent.review("review",net.minecraft.commands.arguments.UuidArgument.getUuid(ctx,"ticket")))))
                .then(Commands.literal("archive").then(Commands.argument("ticket",net.minecraft.commands.arguments.UuidArgument.uuid())
                        .executes(ctx -> ClientAgent.review("archive",net.minecraft.commands.arguments.UuidArgument.getUuid(ctx,"ticket")))))
                .executes(ctx -> open())
                .then(Commands.literal("clear").executes(ctx -> {
                    ClientAgent.clear();
                    return 1;
                }))
                .then(Commands.literal("stop").executes(ctx -> ClientAgent.stop() ? 1 : 0))
                .then(Commands.literal("status").executes(ctx -> status()))
                .then(Commands.argument("message",StringArgumentType.greedyString())
                        .executes(ctx -> ClientAgent.ask(StringArgumentType.getString(ctx,"message"),true) ? 1 : 0))));
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientAgent.logout();
    }

    private static MutableComponent text(String key,Object... args) {
        return Component.translatable(PREFIX + key,args);
    }

    private static void say(Component value) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.displayClientMessage(value,false);
    }

    private static int open() {
        Minecraft.getInstance().tell(com.gaodynasty.lordera.creation.client.CreationWorkbench::openAgent);
        return 1;
    }

    private static int status() {
        AiConfig config = AiConfig.get();
        ClientAgent.select();
        if (!config.localAgent) {
            say(ClientAgent.label("shared_status",ClientAgent.rounds()).copy().withStyle(ChatFormatting.AQUA));
            return 1;
        }
        String key = config.resolvedApiKey();
        String model = AiClient.redact(config.resolvedModel(),key);
        say(text("status",Component.translatable(config.provider.languageKey()),model,
                text(key.isEmpty() ? "key_missing" : "key_set"),ClientAgent.rounds(),McpClientManager.cachedTools().size())
                .withStyle(ChatFormatting.AQUA));
        return 1;
    }

    static void showReply(String model,long elapsed,String reply) {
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
