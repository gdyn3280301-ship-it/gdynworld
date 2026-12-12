package com.gaodynasty.gdynworld.internal.slot.effect;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.EffectScript;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * {@code /lordera effect give <实体> <脚本> [秒] [等级]}、{@code clear <实体> [脚本]}：按脚本 ID 加、清效果
 * （空位用了多少看 {@code /lordera slots}）。原版 {@code /effect} 也能用，只是要写空位名（{@code gdynworld:effect_debuff_3}）。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
final class EffectCommands {
    private EffectCommands() {}

    @SubscribeEvent
    static void onRegister(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").then(Commands.literal("effect").requires(s -> s.hasPermission(2))
                .then(Commands.literal("list").executes(c -> listEffects(c.getSource())))
                .then(Commands.literal("give").then(Commands.argument("targets", EntityArgument.entities())
                        .then(Commands.argument("script", StringArgumentType.string())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(ScriptRuntime.effectScriptIds().stream()
                                        .map(id -> "\"" + id + "\""), b))
                                .executes(c -> give(c, 30, 0))
                                .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 1_000_000))
                                        .executes(c -> give(c, IntegerArgumentType.getInteger(c, "seconds"), 0))
                                        .then(Commands.argument("amplifier", IntegerArgumentType.integer(0, 255))
                                                .executes(c -> give(c, IntegerArgumentType.getInteger(c, "seconds"),
                                                        IntegerArgumentType.getInteger(c, "amplifier"))))))))
                .then(Commands.literal("clear").then(Commands.argument("targets", EntityArgument.entities())
                        .executes(c -> clear(c, null))
                        .then(Commands.argument("script", StringArgumentType.string())
                                .executes(c -> clear(c, StringArgumentType.getString(c, "script"))))))));
    }

    private static int give(CommandContext<CommandSourceStack> c, int seconds, int amplifier) throws CommandSyntaxException {
        String script = StringArgumentType.getString(c, "script");
        int n = 0;
        for (Entity e : EntityArgument.getEntities(c, "targets")) {
            if (e instanceof LivingEntity le) {
                var effect = EffectScript.of(le.level(), script, seconds * 20, amplifier);
                if (effect != null && le.addEffect(effect, c.getSource().getEntity())) {
                    n++;
                }
            }
        }
        int done = n;
        if (done == 0) {
            c.getSource().sendFailure(Component.translatable("commands.gdynworld.effect.give_failed", script));
        } else {
            c.getSource().sendSuccess(() -> Component.translatable("commands.gdynworld.effect.give", done, script), true);
        }
        return done;
    }

    private static int clear(CommandContext<CommandSourceStack> c, String script) throws CommandSyntaxException {
        var server = c.getSource().getServer();
        int n = 0;
        for (Entity e : EntityArgument.getEntities(c, "targets")) {
            if (!(e instanceof LivingEntity le)) {
                continue;
            }
            for (var inst : java.util.List.copyOf(le.getActiveEffects())) {
                if (inst.getEffect().value() instanceof SlotEffect slot && slot.boundId() != null
                        && (script == null || script.equals(slot.boundId())) && le.removeEffect(inst.getEffect())) {
                    n++;
                }
            }
        }
        int done = n;
        c.getSource().sendSuccess(() -> Component.translatable("commands.gdynworld.effect.clear", done), true);
        return done;
    }

    private static int listEffects(CommandSourceStack src) {
        var ids = new java.util.ArrayList<>(ScriptRuntime.effectScriptIds());
        ids.sort(null);
        src.sendSuccess(() -> Component.translatable("commands.gdynworld.effect.list_header", ids.size())
                .withStyle(ChatFormatting.GOLD), false);
        for (String id : ids) {
            String cmd = "/lordera effect give @s \"" + id + "\" 30 0";
            Component line = Component.literal("  - " + id).withStyle(s -> s
                    .withColor(ChatFormatting.AQUA)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, cmd))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            Component.translatable("commands.gdynworld.click_suggest", cmd))));
            src.sendSuccess(() -> line, false);
        }
        if (ids.isEmpty()) {
            src.sendSuccess(() -> Component.translatable("commands.gdynworld.effect.list_empty").withStyle(ChatFormatting.GRAY), false);
        }
        return ids.size();
    }
}
