package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.HashMap;
import java.util.Locale;
import java.util.TreeMap;

/** 服务端通过 {@code /lordera scripts list} 列出脚本，通过 {@code /lordera scripts reload} 重载脚本。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ScriptCommands {
    private ScriptCommands() {}

    @SubscribeEvent
    static void onRegister(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera")
                .then(Commands.literal("scripts").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("reload").executes(ctx -> {
                            var server=ctx.getSource().getServer();
                            ScriptImports.prepare(server,java.util.List.of(),()->ScriptRuntime.reload(server));
                            return 1;
                        }))
                        .then(Commands.literal("delivery").executes(ctx -> ClientScriptSync.delivery(ctx.getSource())))
                        .then(Commands.literal("resend").then(Commands.argument("player", net.minecraft.commands.arguments.EntityArgument.player())
                                .executes(ctx -> ClientScriptSync.resend(ctx.getSource(),
                                        net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx, "player")))))
                        .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))));
    }

    private static int list(CommandSourceStack source) {
        var loaded = new HashMap<String, ScriptType>();
        ScriptRuntime.types().values().forEach(t -> loaded.put(t.id, t));
        var diagnostics = ScriptRuntime.errors();
        var root = ScriptFiles.root();
        source.sendSystemMessage(Component.translatable("message.gdynworld.scripts_folder", root.toString()));
        if (diagnostics.containsKey(root)) {
            source.sendSystemMessage(Component.translatable("message.gdynworld.script_entry_broken", root.toString()));
        }
        var containers = new java.util.HashSet<String>();
        for (var t : loaded.values()) if (t.definition != null) containers.add(t.sourceId);
        var rows = new TreeMap<String, Component>();
        ScriptRuntime.forEachSource((id, path) -> {
            var t = loaded.get(id);
            if (t == null && containers.contains(id) && !diagnostics.containsKey(path)) return;
            var row = t == null ? Component.literal(id) : Component.translatable(
                    "message.gdynworld.script_entry_" + t.kind.name().toLowerCase(Locale.ROOT), id, t.effects.size());
            if (diagnostics.containsKey(path)) {
                row = Component.translatable("message.gdynworld.script_entry_broken", row);
            } else if (t == null) {
                row = Component.translatable("message.gdynworld.script_entry_unloaded", row);
            }
            rows.put(id, row);
        });
        for (var t : loaded.values()) {
            if (t.definition != null) rows.put(t.id, Component.translatable(
                    "message.gdynworld.script_entry_" + t.kind.name().toLowerCase(Locale.ROOT), t.id, 0));
        }
        rows.values().forEach(source::sendSystemMessage);
        return loaded.size();
    }
}
