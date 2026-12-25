package com.gaodynasty.lordera.creation.profile;

import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.profile.Report;
import com.gaodynasty.gdynworld.internal.profile.Sampler;
import com.gaodynasty.gdynworld.internal.profile.Traffic;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** 游戏里采样找卡顿：{@code /lordera profile [秒数]}，或者 start / stop 自己掐。 */
@EventBusSubscriber(modid = CreationExpansion.MOD_ID)
public final class Profiles {
    private static final int LONGEST = 120;
    private static final String KEY = "message.lordera_creation.profile.";

    private Profiles() {}

    public record Saved(Report report, Path dir) {}

    /** 采这么多秒，存好了给结果。已经有人在采会失败。 */
    public static CompletableFuture<Saved> run(int seconds) {
        // 「卡顿记录」开着时本来就在采，等够时间直接取最近这一段
        boolean own = !Sampler.running();
        if (own) {
            Sampler.start(seconds + 5);
            Traffic.start();
        }
        return CompletableFuture.supplyAsync(() -> own ? Report.stop() : Report.recent(seconds),
                CompletableFuture.delayedExecutor(seconds, TimeUnit.SECONDS, Workers.background())).thenApply(Profiles::save);
    }

    private static Saved save(Report report) {
        if (report == null) throw new IllegalStateException("The profile was stopped by someone else");
        Path dir = FMLPaths.GAMEDIR.get().resolve("gdynworld/profiles").resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")));
        try {
            report.write(dir);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return new Saved(report, dir);
    }

    @SubscribeEvent
    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").then(Commands.literal("profile").requires(s -> s.hasPermission(2))
                .executes(c -> timed(c.getSource(), 10))
                .then(Commands.argument("seconds", IntegerArgumentType.integer(1, LONGEST)).executes(c -> timed(c.getSource(), IntegerArgumentType.getInteger(c, "seconds"))))
                .then(Commands.literal("start").executes(c -> {
                    Sampler.start(LONGEST);
                    Traffic.start();
                    c.getSource().sendSuccess(() -> Component.translatable(KEY + "started", LONGEST), false);
                    return 1;
                }))
                .then(Commands.literal("stop").executes(c -> {
                    if (!Sampler.running()) {
                        c.getSource().sendFailure(Component.translatable(KEY + "idle"));
                        return 0;
                    }
                    tell(c.getSource(), Workers.io(() -> save(Report.stop())));
                    return 1;
                }))));
    }

    private static int timed(CommandSourceStack to, int seconds) {
        to.sendSuccess(() -> Component.translatable(KEY + "running", seconds), false);
        tell(to, run(seconds));
        return 1;
    }

    private static void tell(CommandSourceStack to, CompletableFuture<Saved> result) {
        result.whenCompleteAsync((saved, error) -> {
            if (error != null) {
                Throwable why = error.getCause() == null ? error : error.getCause();
                to.sendFailure(Component.translatable(KEY + "failed", why.getMessage() == null ? why.toString() : why.getMessage()));
                return;
            }
            JsonObject o = saved.report.full;
            for (String kind : new String[]{"server", "render"}) if (o.has(kind)) {
                var k = o.getAsJsonObject(kind);
                to.sendSuccess(() -> Component.translatable(KEY + "thread." + kind, k.get("busyPercent").getAsInt()).withStyle(ChatFormatting.GOLD), false);
                line(to, "parts", k.getAsJsonArray("parts"));
                line(to, "scripts", k.getAsJsonArray("scripts"));
                line(to, "methods", k.getAsJsonArray("self"));
            }
            if (o.has("traffic")) {
                var p = o.getAsJsonObject("traffic").getAsJsonArray("packets").get(0).getAsJsonObject();
                to.sendSuccess(() -> Component.translatable(KEY + "traffic", p.get("name").getAsString(), String.format("%.1f", p.get("bytesPerSecond").getAsDouble() / 1024)), false);
            }
            int spikes = o.get("spikeCount").getAsInt();
            if (spikes > 0) to.sendSuccess(() -> Component.translatable(KEY + "spikes", spikes, o.getAsJsonArray("spikes").get(0).getAsJsonObject().get("ms").getAsInt()), false);
            String page = saved.dir.resolve("flame.html").toAbsolutePath().normalize().toString();
            to.sendSuccess(() -> Component.translatable(KEY + "saved", page).withStyle(s -> s.withColor(ChatFormatting.GRAY)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, page))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable("chat.copy.click")))), false);
        }, to.getServer());
    }

    private static void line(CommandSourceStack to, String key, JsonArray rows) {
        if (rows.isEmpty()) return;
        var text = new StringBuilder();
        for (int i = 0; i < Math.min(3, rows.size()); i++) {
            var r = rows.get(i).getAsJsonObject();
            String[] name = r.get("name").getAsString().replace("~", "").split("\\.");
            text.append(i == 0 ? "" : "  ").append(key.equals("methods") && name.length > 1 ? name[name.length - 2] + "." + name[name.length - 1] : String.join(".", name))
                    .append(' ').append(r.get("percent").getAsInt()).append('%');
        }
        to.sendSuccess(() -> Component.translatable(KEY + key, text.toString()), false);
    }
}
