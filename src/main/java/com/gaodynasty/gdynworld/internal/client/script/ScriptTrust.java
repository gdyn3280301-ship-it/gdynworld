package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.api.script.client.ClientSettings;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Properties;

/** 本机按服务器地址设置，永不接受服务端发送的授权。 */
public final class ScriptTrust {
    private ScriptTrust() {}

    private static String address() {
        var server = Minecraft.getInstance().getCurrentServer();
        return server == null ? "" : server.ip.strip().toLowerCase(Locale.ROOT);
    }

    private static final java.nio.file.Path FILE = FMLPaths.CONFIGDIR.get().resolve("gdynworld-client-script-trust.properties");
    private static final Properties overrides = new Properties();
    private static boolean readable = true;
    static {
        if (Files.exists(FILE)) {
            try (var reader = Files.newBufferedReader(FILE)) {
                overrides.load(reader);
            } catch (IOException | IllegalArgumentException e) {
                readable = false;
                LogUtils.getLogger().warn("Cannot read client script trust settings", e);
            }
        }
    }

    static boolean trusted() {
        String key = address();
        if (key.isEmpty() || !readable) return false;
        String value = overrides.getProperty(key);
        if (value != null) return Boolean.parseBoolean(value);
        return Boolean.getBoolean("lordera.devTrustAllClientScripts")
                || key.equalsIgnoreCase(System.getProperty("lordera.trustedClientScriptServer", ""));
    }

    public static void settings(ClientSettings.Page page) {
        String key = address();
        if (key.isEmpty() || !readable) return;
        page.toggle("trust_server_scripts", Component.translatable("config.gdynworld.trust_server"),
                Component.translatable("config.gdynworld.trust_server.desc", key), ScriptTrust::trusted, enabled -> {
                    if (!key.equals(address())) return;
                    overrides.setProperty(key, enabled.toString());
                    try (var writer = Files.newBufferedWriter(FILE)) {
                        overrides.store(writer, "Client script trust per server");
                    } catch (IOException e) {
                        LogUtils.getLogger().warn("Cannot save client script trust settings", e);
                    }
                });
    }
}
