package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** {@code /gdyn scripts reload} (scripts also reload by themselves when files change) and {@code /gdyn scripts list}. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ScriptCommands {
    private ScriptCommands() {}

    @SubscribeEvent
    static void onRegister(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("gdyn")
                .requires(s -> s.hasPermission(2))
                .then(Commands.literal("scripts")
                        .then(Commands.literal("reload").executes(ctx -> {
                            ScriptRuntime.reload(ctx.getSource().getServer());
                            return ScriptRuntime.types().size();
                        }))
                        .then(Commands.literal("list").executes(ctx -> {
                            var source = ctx.getSource();
                            source.sendSystemMessage(Component.translatable("message.gdynworld.scripts_folder", ScriptFiles.root().toString()));
                            ScriptRuntime.types().values().forEach(t -> source.sendSystemMessage(Component.translatable(
                                    t.kind == ScriptType.Kind.NPC ? "message.gdynworld.script_entry_npc" : "message.gdynworld.script_entry_building",
                                    t.name, t.effects.size())));
                            ScriptRuntime.errors().keySet().forEach(f -> source.sendSystemMessage(Component.translatable(
                                    "message.gdynworld.script_entry_broken", ScriptFiles.root().relativize(f).toString())));
                            return ScriptRuntime.types().size();
                        }))));
    }
}
