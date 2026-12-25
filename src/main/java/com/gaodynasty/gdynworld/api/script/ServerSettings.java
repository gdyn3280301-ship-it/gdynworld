package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.config.ServerSettingsManager;
import com.gaodynasty.gdynworld.internal.config.ServerSettingsManager.Definition;
import com.gaodynasty.gdynworld.internal.config.ServerSettingsManager.PageDefinition;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.FieldKind;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 服务端设置注册。字段对在线玩家可见，字段键在全服唯一，建议使用模组 ID 前缀。
 * getter 和 setter 在服务端主线程运行。setter 应当可逆，持久化操作放到 PageBuilder.saveWith。
 * 脚本可在类初始化或 onAttach 中注册，重载会重新收集这些注册。
 */
public final class ServerSettings {
    public static final String EXTERNAL_SCRIPTS = "gdynworld:external_scripts";

    private ServerSettings() {}

    public static void registerPage(String pageId, Component title, int order, Consumer<PageBuilder> builder) {
        Objects.requireNonNull(title);
        Objects.requireNonNull(builder);
        if (pageId.length() > ServerSettingsManager.MAX_KEY_LENGTH || ResourceLocation.tryParse(pageId) == null
                || !pageId.startsWith("gdynworld:") && order < 10) {
            throw new IllegalArgumentException("Invalid settings page id or order: " + pageId);
        }
        var page = new PageBuilder();
        builder.accept(page);
        ServerSettingsManager.register(new PageDefinition(pageId, title, order, List.copyOf(page.fields.values()), page.save));
    }

    public static final class PageBuilder {
        private final LinkedHashMap<String, Definition> fields = new LinkedHashMap<>();
        @Nullable private Consumer<MinecraftServer> save;

        private PageBuilder() {}

        /** 这一页已经有这个字段了。 */
        public boolean has(String key) {
            return fields.containsKey(key);
        }

        /** 本页批量写入后执行一次保存。事务失败时，还原值后会再调用一次。 */
        public PageBuilder saveWith(Consumer<MinecraftServer> save) {
            this.save = Objects.requireNonNull(save);
            return this;
        }

        public PageBuilder boolField(String key, @Nullable Component section, Component label, @Nullable Component hint,
                                     boolean requiresRestart, Function<MinecraftServer, Boolean> getter,
                                     BiConsumer<MinecraftServer, Boolean> setter) {
            return add(key, section, label, hint, FieldKind.BOOL, 0, 0, 1, List.of(), 0, requiresRestart,
                    getter, setter, Boolean::valueOf);
        }

        public PageBuilder intField(String key, @Nullable Component section, Component label, @Nullable Component hint,
                                    int min, int max, int step, boolean requiresRestart, Function<MinecraftServer, Integer> getter,
                                    BiConsumer<MinecraftServer, Integer> setter) {
            if (min > max || step < 1) throw new IllegalArgumentException("Invalid integer range for " + key);
            return add(key, section, label, hint, FieldKind.INT, min, max, step, List.of(), 0, requiresRestart,
                    getter, setter, Integer::valueOf);
        }

        public PageBuilder doubleField(String key, @Nullable Component section, Component label, @Nullable Component hint,
                                       double min, double max, double step, boolean requiresRestart, Function<MinecraftServer, Double> getter,
                                       BiConsumer<MinecraftServer, Double> setter) {
            if (!Double.isFinite(min) || !Double.isFinite(max) || !Double.isFinite(step) || min > max || step <= 0) {
                throw new IllegalArgumentException("Invalid decimal range for " + key);
            }
            return add(key, section, label, hint, FieldKind.DOUBLE, min, max, step, List.of(), 0, requiresRestart,
                    getter, setter, Double::valueOf);
        }

        /** 选项以稳定字符串存储，例如 Java 枚举的 name()。 */
        public PageBuilder enumField(String key, @Nullable Component section, Component label, @Nullable Component hint,
                                     List<String> options, boolean requiresRestart, Function<MinecraftServer, String> getter,
                                     BiConsumer<MinecraftServer, String> setter) {
            options = List.copyOf(options);
            if (options.isEmpty() || options.size() > ServerSettingsManager.MAX_OPTIONS
                    || options.stream().anyMatch(v -> v.isEmpty() || v.length() > ServerSettingsManager.MAX_VALUE_LENGTH)
                    || options.stream().distinct().count() != options.size()) {
                throw new IllegalArgumentException("Invalid enum options for " + key);
            }
            return add(key, section, label, hint, FieldKind.ENUM, 0, 0, 1, options, 0, requiresRestart,
                    getter, setter, Function.identity());
        }

        public PageBuilder stringField(String key, @Nullable Component section, Component label, @Nullable Component hint,
                                       int maxLength, boolean requiresRestart, Function<MinecraftServer, String> getter,
                                       BiConsumer<MinecraftServer, String> setter) {
            return textField(key, section, label, hint, FieldKind.STRING, maxLength, requiresRestart, getter, setter);
        }

        /** getter 返回存储的原始配置（例如环境变量引用）。客户端只收到空串或固定掩码。 */
        public PageBuilder secretField(String key, @Nullable Component section, Component label, @Nullable Component hint,
                                       int maxLength, boolean requiresRestart, Function<MinecraftServer, String> getter,
                                       BiConsumer<MinecraftServer, String> setter) {
            return textField(key, section, label, hint, FieldKind.SECRET, maxLength, requiresRestart, getter, setter);
        }

        private PageBuilder textField(String key, @Nullable Component section, Component label, @Nullable Component hint,
                                      FieldKind kind, int maxLength, boolean requiresRestart,
                                      Function<MinecraftServer, String> getter, BiConsumer<MinecraftServer, String> setter) {
            if (maxLength < 1 || maxLength > ServerSettingsManager.MAX_VALUE_LENGTH) {
                throw new IllegalArgumentException("Invalid maximum string length for " + key);
            }
            return add(key, section, label, hint, kind, 0, 0, 1, List.of(), maxLength, requiresRestart,
                    getter, setter, Function.identity());
        }

        private <T> PageBuilder add(String key, @Nullable Component section, Component label, @Nullable Component hint,
                                    FieldKind kind, double min, double max, double step, List<String> options, int maxLength,
                                    boolean restart, Function<MinecraftServer, T> getter, BiConsumer<MinecraftServer, T> setter,
                                    Function<String, T> parse) {
            if (key.isBlank() || key.length() > ServerSettingsManager.MAX_KEY_LENGTH) {
                throw new IllegalArgumentException("Invalid settings field key: " + key);
            }
            Objects.requireNonNull(label);
            Objects.requireNonNull(getter);
            Objects.requireNonNull(setter);
            var field = new Definition(key, section, label, hint, kind, min, max, step, options, maxLength, restart,
                    server -> Objects.requireNonNull(getter.apply(server), key).toString(),
                    (server, value) -> setter.accept(server, parse.apply(value)));
            if (fields.putIfAbsent(key, field) != null) throw new IllegalArgumentException("Duplicate settings field: " + key);
            return this;
        }
    }
}
