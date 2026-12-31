package com.gaodynasty.lordera.creation.tweaks;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** 创造附属「原版调整」持久化配置（config/lordera_creation_vanilla_tweaks.json）。 */
public final class VanillaTweaksConfig {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile VanillaTweaksConfig instance;

    // 爆炸与破坏
    public boolean disableTntBlockDamage = false;
    public boolean disableCreeperGriefing = false;
    public double tntDamageMultiplier = 1.0;

    // 交通与移动限制
    public boolean forbidLandBoating = false;
    public boolean disableElytraBoost = false;

    // 传送门与维度
    public int maxNetherPortalsPerWorld = 0; // 0 = 不限制
    public int maxNetherPortalSize = 0;      // 0 = 不限制

    // 火把与照明限制
    public boolean limitedTorches = false;
    public int torchBurnMinutes = 20;
    public boolean rainExtinguishesTorches = false;

    // 物品负重与重力倍率
    public boolean enableItemWeight = false;
    public int maxCarryKg = 250;
    public int elytraWeightLimitKg = 80;
    public double worldGravityScale = 1.0;

    public static VanillaTweaksConfig get() {
        VanillaTweaksConfig cur = instance;
        if (cur == null) {
            cur = load();
            instance = cur;
        }
        return cur;
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("lordera_creation_vanilla_tweaks.json");
    }

    private static VanillaTweaksConfig load() {
        Path p = file();
        if (Files.isRegularFile(p)) {
            try {
                VanillaTweaksConfig cfg = GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), VanillaTweaksConfig.class);
                if (cfg != null) return cfg;
            } catch (Exception e) {
                LOGGER.warn("Failed to read {}, using defaults", p, e);
            }
        }
        return new VanillaTweaksConfig();
    }

    public static void save(MinecraftServer server) {
        Path p = file();
        try {
            Files.createDirectories(p.getParent());
            Files.writeString(p, GSON.toJson(get()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Failed to save {}", p, e);
        }
    }
}
