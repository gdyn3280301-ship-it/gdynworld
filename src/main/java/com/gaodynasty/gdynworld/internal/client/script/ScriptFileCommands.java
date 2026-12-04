package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.script.ScriptFileNet;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * OP 在游戏里管理服务端外置脚本的客户端命令（本地文件放在 {@code <游戏目录>/gdynworld/local_scripts/}，路径和脚本 ID 一一对应）：
 * <pre>
 * /lordera script list               列出服务端的外置脚本
 * /lordera script get  server:Foo    下载到 local_scripts/Foo.java
 * /lordera script put  server:Foo    把 local_scripts/Foo.java 发上去（编译不过保留旧版，聊天栏显示行号和诊断）
 * /lordera script delete server:Foo  删除（走卸载流程）
 * </pre>
 * 权限由服务端每次复核，客户端只是入口。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ScriptFileCommands {
    private ScriptFileCommands() {}

    static Path local() {
        return FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve("local_scripts");
    }

    @SubscribeEvent
    static void onRegister(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").then(Commands.literal("script")
                .then(Commands.literal("list").executes(c -> send(ScriptFileNet.Action.LIST, "", "")))
                .then(Commands.literal("get").then(Commands.argument("id", StringArgumentType.greedyString())
                        .executes(c -> send(ScriptFileNet.Action.DOWNLOAD, StringArgumentType.getString(c, "id"), ""))))
                .then(Commands.literal("put").then(Commands.argument("id", StringArgumentType.greedyString())
                        .executes(c -> put(StringArgumentType.getString(c, "id")))))
                .then(Commands.literal("delete").then(Commands.argument("id", StringArgumentType.greedyString())
                        .executes(c -> send(ScriptFileNet.Action.DELETE, StringArgumentType.getString(c, "id"), ""))))));
    }

    private static int send(ScriptFileNet.Action action, String id, String text) {
        PacketDistributor.sendToServer(new ScriptFileNet.Request(action, id.trim(), text));
        return 1;
    }

    private static Path localFile(String id) {
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        return local().resolve(path + ".java").normalize();
    }

    private static int put(String id) {
        Path file = localFile(id.trim());
        if (!file.startsWith(local().normalize()) || !Files.isRegularFile(file)) {
            say(Component.translatable("message.gdynworld.script_file.no_local", file.toString()).withStyle(ChatFormatting.RED));
            return 0;
        }
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            if (text.getBytes(StandardCharsets.UTF_8).length > ScriptFileNet.MAX_FILE) {
                say(Component.translatable("message.gdynworld.script_file.too_big").withStyle(ChatFormatting.RED));
                return 0;
            }
            return send(ScriptFileNet.Action.UPLOAD, id, text);
        } catch (IOException e) {
            say(Component.literal(e.toString()).withStyle(ChatFormatting.RED));
            return 0;
        }
    }

    /** 服务端的结果。 */
    public static void onReply(ScriptFileNet.Reply r) {
        if (!r.ok()) {
            say(Component.translatable("message.gdynworld.script_file.failed", r.id()).withStyle(ChatFormatting.RED));
            r.lines().stream().limit(8).forEach(line -> say(Component.translatableWithFallback(line, line).withStyle(ChatFormatting.GRAY)));
            return;
        }
        switch (r.action()) {
            case LIST -> {
                say(Component.translatable("message.gdynworld.script_file.list", r.lines().size()));
                r.lines().forEach(id -> say(Component.literal("  " + id).withStyle(ChatFormatting.GRAY)));
            }
            case DOWNLOAD -> {
                Path file = localFile(r.id());
                try {
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, r.text(), StandardCharsets.UTF_8);
                    say(Component.translatable("message.gdynworld.script_file.saved", file.toString()));
                } catch (IOException e) {
                    say(Component.literal(e.toString()).withStyle(ChatFormatting.RED));
                }
            }
            case UPLOAD -> say(Component.translatable("message.gdynworld.script_file.uploaded", r.id()).withStyle(ChatFormatting.GREEN));
            case DELETE -> say(Component.translatable("message.gdynworld.script_file.deleted", r.id()));
        }
    }

    private static void say(Component c) {
        if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(c, false);
        }
    }
}
