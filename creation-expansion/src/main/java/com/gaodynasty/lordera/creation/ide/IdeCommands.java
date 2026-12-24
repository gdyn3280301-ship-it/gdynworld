package com.gaodynasty.lordera.creation.ide;

import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** {@code /lordera_creation ide [gradle]}：给本机的脚本包生成一个开箱有补全的工程。 */
@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
final class IdeCommands {
    private static final String LANG = "message.lordera_creation.ide.", BUILTIN = "lordera-builtin";

    private IdeCommands() {}

    @SubscribeEvent
    static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(CreationExpansion.MOD_ID).then(Commands.literal("ide")
                .executes(c -> generate(false))
                .then(Commands.literal("gradle").executes(c -> generate(true)))));
    }

    private static int generate(boolean gradle) {
        Path out = FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve(gradle ? "ide-gradle" : "ide").toAbsolutePath().normalize();
        List<IdeProject.Module> modules = new ArrayList<>();
        Path builtin = out.resolve("lordera/builtin");
        modules.add(new IdeProject.Module(BUILTIN, List.of(builtin), List.of()));
        for (var p : Packs.active()) {
            List<Path> sources = new ArrayList<>();
            for (String kind : new String[]{Packs.SERVER_SCRIPTS, Packs.CLIENT_SCRIPTS, Packs.TESTS}) {
                if (Files.isDirectory(p.dir(kind))) sources.add(p.dir(kind));
            }
            List<String> depends = new ArrayList<>(List.of(BUILTIN));
            Packs.visibleFrom(p.id()).stream().filter(d -> !d.equals(p.id())).sorted().forEach(depends::add);
            modules.add(new IdeProject.Module(p.id(), sources, depends));
        }
        Workers.background().execute(() -> {
            MutableComponent message;
            try {
                copyBuiltin(builtin);
                List<Path> jars = classpath(out.resolve("lordera/libs"));
                List<String> kept = gradle ? IdeProject.gradle(out, jars, modules) : IdeProject.idea(out, jars, modules);
                String path = out.toString();
                message = Component.translatable(LANG + "done", modules.size() - 1, Component.literal(path).withStyle(s -> s.withUnderlined(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, path))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable(LANG + "copy"))))).withStyle(ChatFormatting.GREEN);
                if (!kept.isEmpty()) message.append("\n").append(Component.translatable(LANG + "kept", String.join(", ", kept)).withStyle(ChatFormatting.GRAY));
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().error("Could not write the script IDE project", e);
                message = Component.translatable(LANG + "failed", String.valueOf(e.getMessage())).withStyle(ChatFormatting.RED);
            }
            var shown = message;
            Minecraft.getInstance().execute(() -> {
                if (Minecraft.getInstance().player != null) Minecraft.getInstance().player.sendSystemMessage(shown);
            });
        });
        return 1;
    }

    /** 现在这个游戏用的全部 jar。套在别的 jar 里的抄一份出来。 */
    private static List<Path> classpath(Path libs) throws IOException {
        Set<Path> out = new LinkedHashSet<>();
        for (var info : ModList.get().getModFiles()) {
            Path p = info.getFile().getFilePath();
            if (p.getFileSystem() != FileSystems.getDefault()) {
                if (!Files.isRegularFile(p)) continue;
                Path copy = libs.resolve(p.getFileName().toString());
                if (Files.notExists(copy) || Files.size(copy) != Files.size(p)) {
                    Files.createDirectories(libs);
                    Files.write(copy, Files.readAllBytes(p));
                }
                p = copy;
            }
            out.add(p.toAbsolutePath().normalize());
        }
        for (String property : new String[]{"java.class.path", "legacyClassPath", "jdk.module.path"}) {
            for (String s : System.getProperty(property, "").split(File.pathSeparator)) {
                if (!s.isBlank()) out.add(Path.of(s).toAbsolutePath().normalize());
            }
        }
        return out.stream().filter(Files::exists).toList();
    }

    /** 模组自带的脚本是源码，抄出来才有补全和跳转。改这份不影响游戏。 */
    private static void copyBuiltin(Path to) throws IOException {
        Files.createDirectories(to);
        Set<Path> want = new LinkedHashSet<>();
        for (var info : ModList.get().getModFiles()) {
            Path root = info.getFile().findResource("lordera_scripts");
            if (root == null || !Files.isDirectory(root)) continue;
            try (var walk = Files.walk(root)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    if (!p.toString().endsWith(".java")) continue;
                    Path target = to.resolve(root.relativize(p).toString()).normalize();
                    if (!target.startsWith(to)) continue;
                    Files.createDirectories(target.getParent());
                    Files.write(target, Files.readAllBytes(p));
                    want.add(target);
                }
            }
        }
        try (var walk = Files.walk(to)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) if (!want.contains(p)) Files.delete(p);
        }
    }
}
