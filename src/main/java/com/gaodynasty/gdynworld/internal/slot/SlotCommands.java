package com.gaodynasty.gdynworld.internal.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Map;
import java.util.TreeMap;

/**
 * {@code /lordera slots}：查看所有空位池使用率；
 * {@code /lordera slots list [池名]}：查看每个池子里具体注册了哪些 ID 及其槽位号（覆盖物品、方块、效果、属性、药水、附魔、伤害、音效、统计、创造栏等全部槽位池）。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
final class SlotCommands {
    private SlotCommands() {}

    @SubscribeEvent
    static void onRegister(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").then(Commands.literal("slots").requires(s -> s.hasPermission(2))
                .executes(c -> summary(c.getSource()))
                .then(Commands.literal("list")
                        .executes(c -> listPool(c.getSource(), null))
                        .then(Commands.argument("pool", StringArgumentType.string())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        SlotPool.all().stream().map(p -> p.key.contains(".") ? "\"" + p.key + "\"" : p.key), b))
                                .executes(c -> listPool(c.getSource(), StringArgumentType.getString(c, "pool")))))
                .then(Commands.literal("free")
                        .then(Commands.argument("pool", StringArgumentType.string())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        SlotPool.all().stream().map(p -> p.key.contains(".") ? "\"" + p.key + "\"" : p.key), b))
                                .then(Commands.argument("id", StringArgumentType.string())
                                        .suggests((c, b) -> {
                                            String pk = StringArgumentType.getString(c, "pool");
                                            SlotPool<?> target = findPool(pk);
                                            if (target == null) return b.buildFuture();
                                            SlotAssignments a = SlotAssignments.get(c.getSource().getServer());
                                            return SharedSuggestionProvider.suggest(
                                                    a.used(target).values().stream().map(id -> "\"" + id + "\""), b);
                                        })
                                        .executes(c -> freeSlot(c.getSource(),
                                                StringArgumentType.getString(c, "pool"),
                                                StringArgumentType.getString(c, "id"))))))));
    }

    private static int summary(CommandSourceStack src) {
        SlotAssignments a = SlotAssignments.get(src.getServer());
        for (SlotPool<?> p : SlotPool.all()) {
            int used = a.used(p).size();
            String cmd = "/lordera slots list " + (p.key.contains(".") ? "\"" + p.key + "\"" : p.key);
            Component line = Component.translatable("commands.gdynworld.slots", p.key, used, p.size(), p.nextSize())
                    .withStyle(s -> s
                            .withColor(used > 0 ? ChatFormatting.WHITE : ChatFormatting.GRAY)
                            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd))
                            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                    Component.translatable("commands.gdynworld.slots.click_detail", p.key))));
            src.sendSuccess(() -> line, false);
        }
        return SlotPool.all().size();
    }

    private static int listPool(CommandSourceStack src, String poolKey) {
        SlotAssignments a = SlotAssignments.get(src.getServer());
        if (poolKey != null) {
            SlotPool<?> target = null;
            for (SlotPool<?> p : SlotPool.all()) {
                if (p.key.equals(poolKey)) {
                    target = p;
                    break;
                }
            }
            if (target == null) {
                src.sendFailure(Component.translatable("commands.gdynworld.slots.unknown_pool", poolKey));
                return 0;
            }
            return printPoolEntries(src, target, a.used(target), true);
        }

        int total = 0;
        for (SlotPool<?> p : SlotPool.all()) {
            Map<Integer, String> used = a.used(p);
            if (!used.isEmpty()) {
                total += printPoolEntries(src, p, used, false);
            }
        }
        if (total == 0) {
            src.sendSuccess(() -> Component.translatable("commands.gdynworld.slots.list_empty").withStyle(ChatFormatting.GRAY), false);
        }
        return total;
    }

    private static int printPoolEntries(CommandSourceStack src, SlotPool<?> pool, Map<Integer, String> used, boolean showEmpty) {
        src.sendSuccess(() -> Component.translatable("commands.gdynworld.slots.list_header",
                pool.key, used.size(), pool.size()).withStyle(ChatFormatting.GOLD), false);
        if (used.isEmpty()) {
            if (showEmpty) {
                src.sendSuccess(() -> Component.translatable("commands.gdynworld.slots.pool_empty").withStyle(ChatFormatting.GRAY), false);
            }
            return 0;
        }
        TreeMap<Integer, String> sorted = new TreeMap<>(used);
        for (var e : sorted.entrySet()) {
            String lineText = "  [" + e.getKey() + "] " + e.getValue() + " (" + GdynWorld.MOD_ID + ":" + pool.prefix + e.getKey() + ")";
            src.sendSuccess(() -> Component.literal(lineText).withStyle(ChatFormatting.AQUA), false);
        }
        return sorted.size();
    }

    private static SlotPool<?> findPool(String poolKey) {
        for (SlotPool<?> p : SlotPool.all()) {
            if (p.key.equals(poolKey)) {
                return p;
            }
        }
        return null;
    }

    private static int freeSlot(CommandSourceStack src, String poolKey, String id) {
        SlotPool<?> target = findPool(poolKey);
        if (target == null) {
            src.sendFailure(Component.translatable("commands.gdynworld.slots.unknown_pool", poolKey));
            return 0;
        }
        if (com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.boundIds().contains(id)
                || com.gaodynasty.gdynworld.internal.slot.effect.EffectSlots.find(src.getServer(), id) != null) {
            src.sendFailure(Component.translatable("commands.gdynworld.slots.free_in_use", id, poolKey));
            return 0;
        }
        SlotAssignments a = SlotAssignments.get(src.getServer());
        int freed = a.release(target, id);
        if (freed < 0) {
            src.sendFailure(Component.translatable("commands.gdynworld.slots.free_not_found", id, poolKey));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable("commands.gdynworld.slots.freed", id, poolKey, freed)
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }
}
