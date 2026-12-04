package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.internal.script.ClientScriptLoader;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import net.minecraft.nbt.CompoundTag;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户端脚本的参数：{@code ClientScript} 里的 {@link Param} 静态句柄（数值、开关、选项），和服务端脚本同一套 SoA。值存在本机
 * {@code config/gdynworld-client-scripts.json}，按「脚本 ID → 参数 ID」记，脚本初始化前恢复；热重载后按同样的 ID 接回来。
 * 在 Esc 菜单「领主纪元」设置页和客户端脚本管理里按脚本分组显示、修改。
 */
public final class ClientScriptParams {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new Gson();

    /** 一个参数：哪个脚本、哪个句柄。 */
    public record Def(String scriptId, Object script, Param<?> param) {
        public String id() {
            return param.id();
        }

        public boolean isBoolean() {
            return param.kind() == 1;
        }

        public double get() {
            return param.number(script);
        }

        public String text() {
            return param.text(script);
        }
    }

    private static final List<Def> DEFS = new ArrayList<>();
    private static Map<String, Map<String, String>> saved = new LinkedHashMap<>();

    private ClientScriptParams() {}

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("gdynworld-client-scripts.json");
    }

    public static List<Def> all() {
        return List.copyOf(DEFS);
    }

    /** 收集参数句柄、分槽位，恢复本机存的值（在脚本 init 之前调）。 */
    static void bind(List<ClientScriptLoader.Loaded> scripts) {
        DEFS.clear();
        load();
        java.util.Map<Class<?>, Param.Slots> tables = new java.util.HashMap<>();
        for (var l : scripts) {
            if (!(l.script() instanceof com.gaodynasty.gdynworld.api.script.ParamHolder holder)) {
                continue;
            }
            Class<?> cls = l.script().getClass();
            List<Param<?>> handles = new ArrayList<>();
            for (Field f : cls.getDeclaredFields()) {
                if (!Param.class.isAssignableFrom(f.getType()) || !Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                try {
                    f.setAccessible(true);
                    if (f.get(null) instanceof Param<?> p) {
                        handles.add(p);
                    }
                } catch (IllegalAccessException e) {
                    LOGGER.warn("Client script param {} could not be read", f.getName(), e);
                }
            }
            if (handles.isEmpty()) {
                continue;
            }
            Param.Slots slots = tables.computeIfAbsent(cls, c -> handles.get(0).slotTable() != null
                    ? handles.get(0).slotTable() : new Param.Slots(handles.toArray(new Param<?>[0])));
            CompoundTag values = new CompoundTag();
            saved.getOrDefault(l.id(), Map.of()).forEach((k, v) -> {
                try {
                    values.putDouble(k, Double.parseDouble(v));
                } catch (NumberFormatException ignored) {
                    // 坏值：用默认
                }
            });
            slots.attach(holder, values, null);
            handles.sort(java.util.Comparator.comparingInt(Param::sortOrder));
            for (Param<?> p : handles) {
                DEFS.add(new Def(l.id(), l.script(), p));
            }
        }
    }

    /** 改一个参数：按范围和步长修正，写进这一列并存盘。 */
    public static void set(Def d, double value) {
        d.param().setNumber(d.script(), value);
        saved.computeIfAbsent(d.scriptId(), k -> new LinkedHashMap<>()).put(d.id(), Double.toString(d.get()));
        save();
    }

    /** 数字参数按步长往上加一格，到顶回到最小；开关取反；选项换下一个。 */
    public static void step(Def d) {
        if (d.isBoolean()) {
            set(d, d.get() > 0 ? 0 : 1);
            return;
        }
        if (d.param().kind() == 2) {
            set(d, d.get() + 1);
            return;
        }
        double next = d.get() + d.param().stepSize();
        set(d, next > d.param().max() + 1e-9 ? d.param().min() : next);
    }

    private static void load() {
        try {
            if (Files.isRegularFile(file())) {
                Map<String, Map<String, String>> m = GSON.fromJson(Files.readString(file(), StandardCharsets.UTF_8),
                        new TypeToken<Map<String, Map<String, String>>>() {}.getType());
                saved = m != null ? new LinkedHashMap<>(m) : new LinkedHashMap<>();
            }
        } catch (Exception e) {
            LOGGER.warn("Could not read client script params", e);
            saved = new LinkedHashMap<>();
        }
    }

    private static void save() {
        try {
            Files.writeString(file(), GSON.toJson(saved), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("Could not save client script params", e);
        }
    }
}
