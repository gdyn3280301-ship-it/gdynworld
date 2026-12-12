package com.gaodynasty.gdynworld.internal.faction;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.territory.Territory;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Arrays;

/** {@code /lordera faction} (展示), {@code /lordera faction <colour>} (加入), {@code /lordera faction leave}. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class FactionCommands {
    private FactionCommands() {}

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> colours(
            com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx,
            com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        return SharedSuggestionProvider.suggest(Arrays.stream(DyeColor.values()).map(DyeColor::getName), b);
    }

    @SubscribeEvent
    static void onRegister(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").then(Commands.literal("faction")
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    DyeColor c = Factions.get(player.server).of(player.getUUID());
                    player.sendSystemMessage(c != null
                            ? Component.translatable("message.gdynworld.faction_current", Factions.name(c).copy().withColor(Factions.rgb(c)))
                            : Component.translatable("message.gdynworld.faction_none"));
                    return 1;
                })
                .then(Commands.literal("leave").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    Factions.get(player.server).set(player.getUUID(), null);
                    Territory.invalidateAll();
                    player.sendSystemMessage(Component.translatable("message.gdynworld.faction_left"));
                    return 1;
                }))
                // 阵营之间的关系（OP）：/lordera faction relation red blue ally|neutral|hostile
                .then(Commands.literal("relation").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("a", StringArgumentType.word()).suggests(FactionCommands::colours)
                                .then(Commands.argument("b", StringArgumentType.word()).suggests(FactionCommands::colours)
                                        .then(Commands.argument("relation", StringArgumentType.word())
                                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(new String[]{"ally", "neutral", "hostile"}, b))
                                                .executes(ctx -> {
                                                    DyeColor a = DyeColor.byName(StringArgumentType.getString(ctx, "a"), null);
                                                    DyeColor b = DyeColor.byName(StringArgumentType.getString(ctx, "b"), null);
                                                    com.gaodynasty.gdynworld.api.script.Relation r = switch (StringArgumentType.getString(ctx, "relation")) {
                                                        case "ally" -> com.gaodynasty.gdynworld.api.script.Relation.ALLY;
                                                        case "neutral" -> com.gaodynasty.gdynworld.api.script.Relation.NEUTRAL;
                                                        case "hostile" -> com.gaodynasty.gdynworld.api.script.Relation.HOSTILE;
                                                        default -> null;
                                                    };
                                                    if (a == null || b == null || r == null || a == b) {
                                                        ctx.getSource().sendFailure(Component.translatable("message.gdynworld.faction_unknown"));
                                                        return 0;
                                                    }
                                                    Factions.get(ctx.getSource().getServer()).setRelation(Factions.sideOf(a), Factions.sideOf(b), r);
                                                    ctx.getSource().sendSuccess(() -> Component.translatable("message.gdynworld.faction_relation",
                                                            Factions.name(a).copy().withColor(Factions.rgb(a)),
                                                            Factions.name(b).copy().withColor(Factions.rgb(b)),
                                                            Component.translatable("relation.gdynworld." + r.name().toLowerCase(java.util.Locale.ROOT))), true);
                                                    return 1;
                                                })))))
                .then(Commands.argument("colour", StringArgumentType.word())
                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(Arrays.stream(DyeColor.values()).map(DyeColor::getName), b))
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            DyeColor c = DyeColor.byName(StringArgumentType.getString(ctx, "colour"), null);
                            if (c == null) {
                                player.sendSystemMessage(Component.translatable("message.gdynworld.faction_unknown"));
                                return 0;
                            }
                            Factions.get(player.server).set(player.getUUID(), c);
                            Territory.invalidateAll();
                            player.sendSystemMessage(Component.translatable("message.gdynworld.faction_joined",
                                    Factions.name(c).copy().withColor(Factions.rgb(c))));
                            return 1;
                        }))));
    }
}
