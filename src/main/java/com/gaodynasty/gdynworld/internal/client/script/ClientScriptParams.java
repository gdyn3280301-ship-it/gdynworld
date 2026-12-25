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

    /** 一个参数：哪个脚本、存在哪个对象上（脚本或组件）、哪个句柄、键（组件里的是 {@code 组件名.id}）。 */
    public record Def(String scriptId, Object script, Param<?> param, String key) {
        public String id() {
            return key;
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
            l.script().engineBindParts();
            Map<String, String> mine = saved.getOrDefault(l.id(), Map.of());
            bindHolder(l, holder, l.script().getClass(), "", mine, tables);
            for (var part : l.script().parts()) {
                bindHolder(l, part, part.getClass(), com.gaodynasty.gdynworld.internal.script.Components.nameOf(part) + ".", mine, tables);
            }
        }
    }

    /** 一个参数持有者（脚本本身或一个组件）：沿继承链收静态句柄，按类分槽位，恢复本机存的值。 */
    private static void bindHolder(ClientScriptLoader.Loaded l, Object holder, Class<?> cls, String prefix,
                                   Map<String, String> mine, Map<Class<?>, Param.Slots> tables) {
        List<Param<?>> handles = new ArrayList<>();
        for (Field f : com.gaodynasty.gdynworld.internal.script.ScriptInherit.fieldsBaseFirst(cls)) {
            if (!Param.class.isAssignableFrom(f.getType()) || !Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            try {
                f.setAccessible(true);
                if (f.get(null) instanceof Param<?> p && !handles.contains(p)) {
                    handles.add(p);
                    p.declaredIn(f.getDeclaringClass());
                }
            } catch (IllegalAccessException e) {
                LOGGER.warn("Client script param {} could not be read", f.getName(), e);
            }
        }
        if (handles.isEmpty()) {
            return;
        }
        Param.Slots slots = tables.computeIfAbsent(cls, c -> {
            for (Param<?> p : handles) {   // 家族里先建过表（基类、兄弟子类）就接着用，缺的列补上
                if (p.slotTable() != null) {
                    Param.Slots t = p.slotTable();
                    handles.forEach(t::add);
                    return t;
                }
            }
            return new Param.Slots(handles.toArray(new Param<?>[0]));
        });
        CompoundTag values = new CompoundTag();
        mine.forEach((k, v) -> {
            if (!k.startsWith(prefix) || k.indexOf('.', prefix.length()) >= 0) return;   // 只要这一层的
            try {
                values.putDouble(k.substring(prefix.length()), Double.parseDouble(v));
            } catch (NumberFormatException ignored) {
                // 坏值：用默认
            }
        });
        slots.attach(holder, values, null);
        handles.sort(java.util.Comparator.comparingInt(Param::sortOrder));
        for (Param<?> p : handles) {
            DEFS.add(new Def(l.id(), holder, p, prefix + p.id()));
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
