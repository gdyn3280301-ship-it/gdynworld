package com.gaodynasty.gdynworld.internal.client.uikit;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** 记住窗口拖到哪、拉多大、里面怎么分栏，下次打开照旧。存在本机 {@code config/gdynworld-ui.properties}。 */
public final class UiMemory {
    private static final Properties KEPT = new Properties();
    private static boolean loaded, changed;

    private UiMemory() {}

    private static Path file() { return FMLPaths.CONFIGDIR.get().resolve("gdynworld-ui.properties"); }

    private static void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.isRegularFile(file())) return;
        try (var in = Files.newBufferedReader(file())) {
            KEPT.load(in);
        } catch (IOException | IllegalArgumentException e) {
            LogUtils.getLogger().warn("[UIKit] Could not read window layouts: {}", e.toString());
        }
    }

    public static @Nullable String get(String key) {
        load();
        return KEPT.getProperty(key);
    }

    /** null 表示忘掉。 */
    public static void put(String key, @Nullable String value) {
        load();
        Object old = value == null ? KEPT.remove(key) : KEPT.put(key, value);
        changed |= !java.util.Objects.equals(old, value);
    }

    public static void clear() {
        load();
        changed |= !KEPT.isEmpty();
        KEPT.clear();
    }

    public static void save() {
        if (!changed) return;
        changed = false;
        try (var out = Files.newBufferedWriter(file())) {
            KEPT.store(out, null);
        } catch (IOException e) {
            LogUtils.getLogger().warn("[UIKit] Could not save window layouts: {}", e.toString());
        }
    }
}
