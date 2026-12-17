package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.lordera.creation.CreationExpansion;
import com.gaodynasty.lordera.creation.sync.OpSyncClient.Action;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
final class OpSyncCommands {
    private OpSyncCommands() {}

    @SubscribeEvent
    static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(CreationExpansion.MOD_ID).then(Commands.literal("sync")
                .then(Commands.literal("init").executes(c -> OpSyncClient.init()))
                .then(Commands.literal("result").executes(c -> OpSyncClient.start(Action.RESULT, false, false, "", 0)))
                .then(Commands.literal("status").executes(c -> OpSyncClient.start(Action.STATUS, false, false, "", 0)))
                .then(filter("pull", Action.PULL, false, false).then(filter("force", Action.PULL, true, false)))
                .then(filter("push", Action.PUSH, false, false)
                        .then(filter("force", Action.PUSH, true, false).then(filter("delete", Action.PUSH, true, true)))
                        .then(filter("delete", Action.PUSH, false, true).then(filter("force", Action.PUSH, true, true))))
                .then(Commands.literal("upload").then(Commands.argument("pack", StringArgumentType.word())
                        .suggests((c, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(localPacks(), builder))
                        .executes(c -> OpSyncClient.upload(StringArgumentType.getString(c, "pack"), false))
                        .then(Commands.literal("delete")
                                .executes(c -> OpSyncClient.upload(StringArgumentType.getString(c, "pack"), true)))))
                .then(Commands.literal("log").executes(c -> OpSyncClient.start(Action.LOG, false, false, "", 0)))
                .then(Commands.literal("rollback").then(Commands.argument("rev", IntegerArgumentType.integer(0))
                        .executes(c -> OpSyncClient.start(Action.ROLLBACK, false, false, "", IntegerArgumentType.getInteger(c, "rev")))))));
    }

    /** 本机全局包目录下的文件夹包，给 upload 补全。 */
    private static java.util.List<String> localPacks() {
        var root = com.gaodynasty.gdynworld.internal.pack.Packs.globalRoot();
        try (var paths = java.nio.file.Files.list(root)) {
            return paths.filter(p -> java.nio.file.Files.isRegularFile(p.resolve("pack.json")))
                    .map(p -> p.getFileName().toString()).sorted().toList();
        } catch (java.io.IOException | RuntimeException e) {
            return java.util.List.of();
        }
    }

    private static LiteralArgumentBuilder<CommandSourceStack> filter(String literal, Action action, boolean force, boolean delete) {
        return Commands.literal(literal)
                .executes(c -> OpSyncClient.start(action, force, delete, "", 0))
                .then(Commands.argument("path", StringArgumentType.greedyString())
                        .executes(c -> OpSyncClient.start(action, force, delete, StringArgumentType.getString(c, "path"), 0)));
    }
}
