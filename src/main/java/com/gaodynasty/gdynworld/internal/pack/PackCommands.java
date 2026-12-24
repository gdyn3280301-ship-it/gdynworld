package com.gaodynasty.gdynworld.internal.pack;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code /lordera packs}：列出脚本包和加载不了的原因；{@code enable|disable <包> [world]} 开关（记在全局或世界的 packs.json）；
 * {@code reload} 重新扫包并重载脚本；{@code audit [包]} 看包用了哪些敏感能力；{@code owner add|remove <包> <玩家>} 授权；{@code create <ID> [world]} 建空包；
 * {@code mine} 看自己是哪些包的所有者。不是 OP 的只能用 {@code mine}、{@code create}（按服务端设置限量）。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
final class PackCommands {
    private PackCommands() {}

    @SubscribeEvent
    static void onCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").then(Commands.literal("packs")
                .executes(PackCommands::list)
                .then(Commands.literal("list").executes(PackCommands::list))
                .then(Commands.literal("mine").executes(PackCommands::mine))
                .then(Commands.literal("diff")
                        .executes(c -> diff(c, null))
                        .then(Commands.argument("pack", StringArgumentType.word()).suggests(PackCommands::suggest)
                                .executes(c -> diff(c, StringArgumentType.getString(c, "pack")))))
                .then(Commands.literal("audit").requires(s -> s.hasPermission(2))
                        .executes(c -> audit(c, null))
                        .then(Commands.argument("pack", StringArgumentType.word()).suggests(PackCommands::suggest)
                                .executes(c -> audit(c, StringArgumentType.getString(c, "pack")))))
                .then(Commands.literal("create").then(Commands.argument("id", StringArgumentType.word())
                        .executes(c -> create(c, false))
                        .then(Commands.literal("world").executes(c -> create(c, true)))))
                .then(Commands.literal("owner").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("add").then(Commands.argument("pack", StringArgumentType.word()).suggests(PackCommands::suggest)
                                .then(Commands.argument("players", GameProfileArgument.gameProfile()).executes(c -> owner(c, true)))))
                        .then(Commands.literal("remove").then(Commands.argument("pack", StringArgumentType.word()).suggests(PackCommands::suggest)
                                .then(Commands.argument("players", GameProfileArgument.gameProfile()).executes(c -> owner(c, false))))))
                .then(Commands.literal("reload").requires(s -> s.hasPermission(2)).executes(c -> {
                    Packs.refresh();
                    reload(c.getSource());
                    return list(c);
                }))
                .then(toggle("enable", true))
                .then(toggle("disable", false))));
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggest(
            CommandContext<CommandSourceStack> c, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        return SharedSuggestionProvider.suggest(known(), b);
    }

    /** 列出包用到的敏感能力，和 pack.json 的 permissions 对一对。只是给人看，不拦。 */
    private static int audit(CommandContext<CommandSourceStack> c, @org.jetbrains.annotations.Nullable String only) {
        var src = c.getSource();
        int shown = 0;
        for (var p : Packs.active()) {
            if (only != null && !only.equals(p.id())) continue;
            shown++;
            var used = com.gaodynasty.gdynworld.internal.script.ScriptAudit.of(p);
            var line = Component.translatable("message.gdynworld.packs.audit.pack", p.id());
            if (used.isEmpty()) line.append(Component.translatable("message.gdynworld.packs.audit.none"));
            boolean first = true;
            for (var e : used.entrySet()) {
                boolean declared = p.permissions().contains(e.getKey());
                var where = Component.literal(String.join("\n", e.getValue().stream().limit(20).toList()));
                if (!first) line.append(", ");
                first = false;
                line.append(Component.translatable(declared ? "message.gdynworld.packs.audit.declared" : "message.gdynworld.packs.audit.undeclared",
                        Component.translatable("permission.gdynworld." + e.getKey()), e.getValue().size())
                        .withStyle(s -> s.withColor(declared ? ChatFormatting.GRAY : ChatFormatting.YELLOW)
                                .withHoverEvent(new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT, where))));
            }
            src.sendSystemMessage(line);
            var unused = p.permissions().stream().filter(x -> !used.containsKey(x) && com.gaodynasty.gdynworld.internal.script.ScriptAudit.KNOWN.contains(x)).toList();
            if (!unused.isEmpty()) src.sendSystemMessage(Component.translatable("message.gdynworld.packs.audit.unused", String.join(", ", unused)).withStyle(ChatFormatting.GRAY));
        }
        if (shown == 0) src.sendFailure(Component.translatable("message.gdynworld.packs.audit.no_pack", String.valueOf(only)));
        else src.sendSystemMessage(Component.translatable("message.gdynworld.packs.audit.note").withStyle(ChatFormatting.GRAY));
        return shown;
    }

    /** 对比本机与服务端的包差异。 */
    private static int diff(CommandContext<CommandSourceStack> c, @org.jetbrains.annotations.Nullable String packId)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = c.getSource().getPlayerOrException();
        PackDiff.sendTo(player, packId);
        return 1;
    }

    /** 我是哪些包的所有者。 */
    private static int mine(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = c.getSource().getPlayerOrException();
        var owned = Packs.ownedBy(player.getUUID());
        c.getSource().sendSystemMessage(Component.translatable("message.gdynworld.packs.mine",
                owned.isEmpty() ? "-" : String.join(", ", owned)));
        return owned.size();
    }

    /** 建一个空包。OP 随便建（不登记所有者）；其余玩家按服务端设置「每人可建几个包」，建的人是所有者。 */
    private static int create(CommandContext<CommandSourceStack> c, boolean world) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var src = c.getSource();
        String id = StringArgumentType.getString(c, "id");
        var player = src.getPlayer();
        boolean op = src.hasPermission(2);
        if (!op) {
            if (player == null) return 0;
            int limit = com.gaodynasty.gdynworld.internal.config.GdynServerConfig.packsPerPlayer();
            if (Packs.ownedBy(player.getUUID()).size() >= limit) {
                src.sendFailure(Component.translatable("message.gdynworld.packs.limit", limit));
                return 0;
            }
        }
        try {
            Packs.create(id, id, world, op ? null : player.getUUID());
        } catch (java.io.IOException e) {
            src.sendFailure(Component.translatable("message.gdynworld.packs.create_failed", id, e.getMessage()));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable("message.gdynworld.packs.created", id), true);
        reload(src);
        return 1;
    }

    private static int owner(CommandContext<CommandSourceStack> c, boolean add) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String id = StringArgumentType.getString(c, "pack");
        var profiles = GameProfileArgument.getGameProfiles(c, "players");
        for (var p : profiles) Packs.setOwner(id, p.getId(), add);
        String names = String.join(", ", profiles.stream().map(com.mojang.authlib.GameProfile::getName).toList());
        c.getSource().sendSuccess(() -> Component.translatable(add ? "message.gdynworld.packs.owner_added" : "message.gdynworld.packs.owner_removed",
                names, id), true);
        return profiles.size();
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> toggle(String name, boolean on) {
        var id = Commands.argument("pack", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(known(), b));
        return Commands.literal(name).requires(s -> s.hasPermission(2)).then(id
                .executes(c -> set(c, on, false))
                .then(Commands.literal("world").executes(c -> set(c, on, true))));
    }

    private static List<String> known() {
        List<String> out = new ArrayList<>();
        Packs.active().forEach(p -> out.add(p.id()));
        out.addAll(Packs.disabled(false));
        out.addAll(Packs.disabled(true));
        return out;
    }

    private static int set(CommandContext<CommandSourceStack> c, boolean on, boolean world) {
        String id = StringArgumentType.getString(c, "pack");
        if (world && Packs.worldRoot() == null) {
            c.getSource().sendFailure(Component.translatable("message.gdynworld.packs.no_world"));
            return 0;
        }
        Packs.setEnabled(id, on, world);
        c.getSource().sendSuccess(() -> Component.translatable(on ? "message.gdynworld.packs.enabled" : "message.gdynworld.packs.disabled", id), true);
        reload(c.getSource());
        return 1;
    }

    private static void reload(CommandSourceStack src) {
        var server = src.getServer();
        com.gaodynasty.gdynworld.api.script.ScriptImport.prepare(server, List.of(),
                () -> com.gaodynasty.gdynworld.internal.script.ScriptRuntime.reload(server));
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        var src = c.getSource();
        if (!src.hasPermission(2)) {   // 不是 OP 只看自己的
            try {
                return mine(c);
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                return 0;
            }
        }
        src.sendSystemMessage(Component.translatable("message.gdynworld.packs.folder", Packs.globalRoot().toString(),
                Packs.worldRoot() == null ? "-" : Packs.worldRoot().toString()));
        for (var p : Packs.active()) {
            List<String> deps = new ArrayList<>();
            p.depends().forEach(d -> deps.add(d.id() + " " + d.range()));
            var owners = Packs.owners(p.id()).stream().map(u -> src.getServer().getProfileCache() == null ? u.toString()
                    : src.getServer().getProfileCache().get(u).map(com.mojang.authlib.GameProfile::getName).orElse(u.toString())).toList();
            if (!owners.isEmpty()) deps.add("@ " + String.join(", ", owners));
            src.sendSystemMessage(Component.translatable(p.world() ? "message.gdynworld.packs.entry_world" : "message.gdynworld.packs.entry",
                    p.id(), p.version(), p.name(), deps.isEmpty() ? "-" : String.join(", ", deps)).withStyle(ChatFormatting.GREEN));
        }
        for (String d : Packs.disabled(false)) src.sendSystemMessage(Component.translatable("message.gdynworld.packs.off", d).withStyle(ChatFormatting.GRAY));
        for (String d : Packs.disabled(true)) src.sendSystemMessage(Component.translatable("message.gdynworld.packs.off_world", d).withStyle(ChatFormatting.GRAY));
        for (String b : Packs.problems()) src.sendSystemMessage(Component.translatable("message.gdynworld.packs.problem", b).withStyle(ChatFormatting.RED));
        return Packs.active().size();
    }
}
