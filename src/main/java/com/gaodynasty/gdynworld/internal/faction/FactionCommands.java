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

/** {@code /gdyn faction} (show), {@code /gdyn faction <colour>} (join), {@code /gdyn faction leave}. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class FactionCommands {
    private FactionCommands() {}

    @SubscribeEvent
    static void onRegister(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("gdyn").then(Commands.literal("faction")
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
