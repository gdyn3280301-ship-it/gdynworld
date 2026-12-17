package com.gaodynasty.gdynworld.internal.world;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.NpcSpawn;
import com.gaodynasty.gdynworld.api.script.NpcTemplates;
import com.gaodynasty.gdynworld.api.script.SpawnReason;
import com.gaodynasty.gdynworld.internal.npc.library.NpcLibrary;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * {@code /lordera templates}：{@code list}；{@code publish "<分类>" "<名字>" <包> <路径>} 把复制库的一条记录发布成
 * 包里的 NPC 模板（OP 或这个包的所有者）；{@code spawn <模板> [数量]} 在看着的地方放（OP）。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
final class TemplateCommands {
    private TemplateCommands() {}

    @SubscribeEvent
    static void onCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").then(Commands.literal("templates")
                .executes(TemplateCommands::list)
                .then(Commands.literal("list").executes(TemplateCommands::list))
                .then(Commands.literal("publish").then(Commands.argument("category", StringArgumentType.string())
                        .then(Commands.argument("name", StringArgumentType.string())
                                .then(Commands.argument("pack", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(Packs.active().stream()
                                                .filter(p -> !p.zipped()).map(Packs.Pack::id), b))
                                        .then(Commands.argument("path", StringArgumentType.greedyString())
                                                .executes(TemplateCommands::publish))))))
                .then(Commands.literal("spawn").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("template", StringArgumentType.greedyString())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(NpcTemplates.ids(), b))
                                .executes(c -> spawn(c, 1))))
                .then(Commands.literal("spawnmany").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                                .then(Commands.argument("template", StringArgumentType.greedyString())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(NpcTemplates.ids(), b))
                                        .executes(c -> spawn(c, IntegerArgumentType.getInteger(c, "count"))))))));
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        var ids = NpcTemplates.ids();
        c.getSource().sendSystemMessage(Component.translatable("message.gdynworld.templates.list", ids.size(),
                ids.isEmpty() ? "-" : String.join(", ", ids)));
        return ids.size();
    }

    private static int publish(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var player = c.getSource().getPlayerOrException();
        String pack = StringArgumentType.getString(c, "pack");
        String path = StringArgumentType.getString(c, "path").replace('\\', '/');
        if (!Packs.mayEdit(player, pack)) {
            c.getSource().sendFailure(Component.translatable("message.gdynworld.packs.denied", pack));
            return 0;
        }
        if (!path.matches("[a-z0-9_./-]{1,120}") || path.contains("..") || path.startsWith("/")) {
            c.getSource().sendFailure(Component.translatable("message.gdynworld.templates.bad_path", path));
            return 0;
        }
        Path root = pack.equals(Packs.LOCAL) ? Packs.writable() : Packs.get(pack) == null ? null : Packs.get(pack).root();
        if (root == null || Packs.get(pack) != null && Packs.get(pack).zipped()) {
            c.getSource().sendFailure(Component.translatable("message.gdynworld.templates.no_pack", pack));
            return 0;
        }
        Path from = NpcLibrary.recordFile(c.getSource().getServer(), StringArgumentType.getString(c, "category"),
                StringArgumentType.getString(c, "name"));
        if (!Files.isRegularFile(from)) {
            c.getSource().sendFailure(Component.translatable("message.gdynworld.templates.no_record"));
            return 0;
        }
        Path to = NpcTemplates.file(root, path);
        try {
            Files.createDirectories(to.getParent());
            Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            c.getSource().sendFailure(Component.literal(e.toString()));
            return 0;
        }
        String id = pack + ":" + path;
        c.getSource().sendSuccess(() -> Component.translatable("message.gdynworld.templates.published", id), true);
        return 1;
    }

    private static int spawn(CommandContext<CommandSourceStack> c, int count) throws CommandSyntaxException {
        var player = c.getSource().getPlayerOrException();
        String id = StringArgumentType.getString(c, "template");
        if (!NpcTemplates.exists(id)) {
            c.getSource().sendFailure(Component.translatable("message.gdynworld.templates.missing", id));
            return 0;
        }
        var hit = player.pick(32, 1.0F, false);
        var at = hit.getLocation();
        int n = 0;
        for (int i = 0; i < count; i++) {
            var pos = at.add((player.getRandom().nextDouble() - 0.5) * Math.min(count, 6), 0, (player.getRandom().nextDouble() - 0.5) * Math.min(count, 6));
            if (NpcSpawn.at(player.serverLevel(), pos).template(id).reason(SpawnReason.COMMAND).spawn() != null) n++;
        }
        int spawned = n;
        c.getSource().sendSuccess(() -> Component.translatable("message.gdynworld.templates.spawned", spawned, id), true);
        return n;
    }
}
