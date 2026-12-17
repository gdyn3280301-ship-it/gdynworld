package com.gaodynasty.lordera.creation.sync;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/**
 * OP 资源同步的可变上限配置（持久化到 {@code config/lordera_creation_sync.json}，并暴露到服务端设置界面）。
 */
public final class OpSyncConfig {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static volatile OpSyncConfig INSTANCE;

    int maxTreeMb = 1024;
    int maxFileMb = 16;
    int maxFiles = 8192;
    int maxUploadMb = 64;
    int maxUploadFiles = 256;
    int transferTimeoutSeconds = 60;
    int historyKeep = 16;

    private OpSyncConfig() {}

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("lordera_creation_sync.json");
    }

    public static OpSyncConfig get() {
        OpSyncConfig c = INSTANCE;
        if (c == null) {
            synchronized (OpSyncConfig.class) {
                c = INSTANCE;
                if (c == null) {
                    // 离线检查（syncTransactionCheck）没有 FML 路径，用默认值
                    c = FMLPaths.CONFIGDIR.get() == null ? new OpSyncConfig() : load(file());
                    INSTANCE = c;
                }
            }
        }
        return c;
    }

    public static void save(MinecraftServer server) {
        get().clamp();
        get().write(file());
    }

    private void clamp() {
        maxTreeMb = Math.clamp(maxTreeMb, 64, 8192);
        maxFileMb = Math.clamp(maxFileMb, 1, 256);
        maxFiles = Math.clamp(maxFiles, 256, 65536);
        maxUploadMb = Math.clamp(maxUploadMb, 4, 1024);
        maxUploadFiles = Math.clamp(maxUploadFiles, 16, 4096);
        transferTimeoutSeconds = Math.clamp(transferTimeoutSeconds, 15, 600);
        historyKeep = Math.clamp(historyKeep, 2, 64);
    }

    private static OpSyncConfig load(Path path) {
        try {
            if (Files.notExists(path)) return new OpSyncConfig();
            OpSyncConfig c = JSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), OpSyncConfig.class);
            if (c == null) return new OpSyncConfig();
            c.clamp();
            return c;
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().warn("Failed to read lordera_creation_sync.json, using defaults", e);
            return new OpSyncConfig();
        }
    }

    private void write(Path path) {
        try {
            Files.createDirectories(path.getParent());
            Path tmp = Files.createTempFile(path.getParent(), "lordera_creation_sync-", ".tmp");
            try {
                Files.writeString(tmp, JSON.toJson(this), StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, path, ATOMIC_MOVE, REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(tmp, path, REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to save lordera_creation_sync.json", e);
        }
    }

    public static long maxTreeBytes() {
        return get().maxTreeMb * 1024L * 1024L;
    }

    public static int maxFileBytes() {
        return get().maxFileMb * 1024 * 1024;
    }

    public static int maxFiles() {
        return get().maxFiles;
    }

    public static long maxUploadBytes() {
        return get().maxUploadMb * 1024L * 1024L;
    }

    public static int maxUploadFiles() {
        return get().maxUploadFiles;
    }

    public static int maxParts() {
        return Math.max(256, (int) (maxUploadBytes() / (512L * 1024L)) + 64);
    }

    public static long transferTimeoutNanos() {
        return TimeUnit.SECONDS.toNanos(get().transferTimeoutSeconds);
    }

    public static int historyKeep() {
        return get().historyKeep;
    }
}
