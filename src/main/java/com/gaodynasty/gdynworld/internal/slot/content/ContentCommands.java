package com.gaodynasty.gdynworld.internal.slot.content;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.slot.Givables;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.List;
import java.util.Map;

/**
 * {@code /lordera give <玩家> <ID> [数量]}：给脚本里定义的东西（物品、方块，以及登记到 {@link Givables} 的其他种类）。
 * ID 直接写 {@code mypack:ruby}，不用引号，Tab 补全。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
final class ContentCommands {
    private ContentCommands() {}

    @SubscribeEvent
    static void onRegister(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").then(Commands.literal("give").requires(s -> s.hasPermission(2))
                .then(Commands.literal("list")
                        .executes(c -> listGivables(c.getSource(), null))
                        .then(Commands.argument("kind", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(Givables.kinds(), b))
                                .executes(c -> listGivables(c.getSource(), StringArgumentType.getString(c, "kind")))))
                .then(Commands.argument("targets", EntityArgument.players())
                        .then(Commands.argument("id", ResourceLocationArgument.id())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(Givables.ids(), b))
                                .executes(c -> give(c, 1))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 6400))
                                        .executes(c -> give(c, IntegerArgumentType.getInteger(c, "count"))))))));
    }

    private static int listGivables(CommandSourceStack src, String filterKind) {
        Map<String, List<String>> grouped = Givables.idsByKind();
        if (filterKind != null && !grouped.containsKey(filterKind)) {
            src.sendFailure(Component.translatable("commands.gdynworld.give.unknown_kind", filterKind, String.join(", ", grouped.keySet())));
            return 0;
        }
        int total = 0;
        for (var e : grouped.entrySet()) {
            if (filterKind != null && !filterKind.equals(e.getKey())) continue;
            List<String> ids = e.getValue();
            total += ids.size();
            src.sendSuccess(() -> Component.translatable("commands.gdynworld.give.list_header", e.getKey(), ids.size())
                    .withStyle(ChatFormatting.GOLD), false);
            for (String id : ids) {
                String cmd = "/lordera give @s " + id;
                Component line = Component.literal("  - " + id).withStyle(s -> s
                        .withColor(ChatFormatting.AQUA)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, cmd))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                Component.translatable("commands.gdynworld.click_suggest", cmd))));
                src.sendSuccess(() -> line, false);
            }
        }
        if (total == 0) {
            src.sendSuccess(() -> Component.translatable("commands.gdynworld.give.list_empty").withStyle(ChatFormatting.GRAY), false);
        }
        return total;
    }

    private static int give(CommandContext<CommandSourceStack> c, int count) throws CommandSyntaxException {
        String id = ResourceLocationArgument.getId(c, "id").toString();
        ItemStack proto = Givables.stackOf(id);
        if (proto == null) {
            c.getSource().sendFailure(Component.translatable("commands.gdynworld.item.unknown", id));
            return 0;
        }
        int n = 0;
        for (ServerPlayer p : EntityArgument.getPlayers(c, "targets")) {
            int left = count;
            while (left > 0) {
                ItemStack stack = proto.copyWithCount(Math.min(left, proto.getMaxStackSize()));
                left -= stack.getCount();
                if (!p.getInventory().add(stack)) {
                    p.drop(stack, false);
                }
            }
            n++;
        }
        int players = n;
        c.getSource().sendSuccess(() -> Component.translatable("commands.gdynworld.item.give", count, id, players), true);
        return n;
    }
}
