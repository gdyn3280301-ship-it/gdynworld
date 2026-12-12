package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.Button;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.ServerSettings;
import net.minecraft.network.chat.Component;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 脚本参数（{@link Param} 静态句柄、{@link Button} 方法）：解析、挂槽位 / 读档、给面板的状态、玩家改值 / 按按钮。
 * 值是 SoA：每个句柄一列，按挂载实例的槽位存（{@link Param.Slots}）。只在有人看着这个单位时才算面板状态。
 */
public final class ScriptParams {
    /** 一个参数或按钮。{@code kind}：0 数值，1 开关，2 选项（枚举），3 按钮。 */
    record Def(String name, int kind, @Nullable Param<?> param, @Nullable Method button, String label, double min, double max,
               double step, int order) {}

    private ScriptParams() {}

    /** 读一个脚本类里的参数和按钮。 */
    static List<Def> parse(Class<?> cls, Class<?> owner) throws ReflectiveOperationException {
        List<Def> out = new ArrayList<>();
        String script = cls.getSimpleName();
        List<Param<?>> handles = new ArrayList<>();
        for (Field f : cls.getDeclaredFields()) {
            if (!Param.class.isAssignableFrom(f.getType())) {
                continue;
            }
            if (!Modifier.isStatic(f.getModifiers()) || !Modifier.isFinal(f.getModifiers())) {
                throw new IllegalArgumentException("Param " + f.getName() + " must be a static final handle (Param.integer(...) …)");
            }
            f.setAccessible(true);
            Param<?> p = (Param<?>) f.get(null);
            if (p == null || p.definitionOwned()) {
                continue;
            }
            handles.add(p);
            out.add(new Def(p.id(), p.kind(), p, null, label(p.label(), script, p.id()), p.min(), p.max(), p.stepSize(), p.sortOrder()));
        }
        if (!handles.isEmpty() && handles.get(0).slotTable() == null) {   // 同一个类再解析一次时沿用原来的表
            new Param.Slots(handles.toArray(new Param<?>[0]));   // 这个脚本类的槽位表（句柄接上它）
        }
        for (Method m : cls.getDeclaredMethods()) {
            Button b = m.getAnnotation(Button.class);
            if (b == null) {
                continue;
            }
            if (m.getParameterCount() != 1 || !m.getParameterTypes()[0].isAssignableFrom(owner)) {
                throw new IllegalArgumentException("@Button method " + m.getName() + " must take one " + owner.getSimpleName());
            }
            m.setAccessible(true);
            out.add(new Def(m.getName(), 3, null, m, label(b.label(), script, m.getName()), 0, 0, 1, b.order()));
        }
        out.sort(Comparator.comparingInt(Def::order).thenComparing(Def::name));
        return List.copyOf(out);
    }

    static List<Def> defined(String id, List<Param<?>> params) {
        if (params.isEmpty()) return List.of();
        if (params.getFirst().slotTable() == null) new Param.Slots(params.toArray(Param<?>[]::new));
        return params.stream().map(p -> new Def(p.id(), p.kind(), p, null, label(p.label(), id, p.id()),
                p.min(), p.max(), p.stepSize(), p.sortOrder()))
                .sorted(Comparator.comparingInt(Def::order).thenComparing(Def::name)).toList();
    }

    private static String label(String given, String script, String name) {
        return given.isEmpty() ? "param." + script + "." + name : given;
    }

    // ---- 存档：值存在挂载实例的 params 里（参数 ID → 数），跟着挂载走 ----

    /** 面板上的键：挂载 ID + 参数 ID（多开时各是各的）。 */
    private static String key(ScriptHost.Attached a, Def d) {
        return a.rec().id + "." + d.name();
    }

    @Nullable
    private static Param.Slots slots(ScriptHost.Attached a) {
        for (Def d : a.type().params) {
            if (d.param() != null) {
                return d.param().slotTable();
            }
        }
        return null;
    }

    /** 挂上时：给这份脚本分一个槽位，填默认值，再用存档里的值覆盖。 */
    static void restore(ScriptHost.Attached a, Object owner) {
        Param.Slots slots = slots(a);
        if (slots != null) {
            Runnable dirty = owner instanceof net.minecraft.server.MinecraftServer server
                    ? ScriptState.get(server)::setDirty : null;
            slots.attach(a.script(), a.rec().params, dirty);
        }
    }

    /** 摘掉时：槽位空出来。 */
    static void release(ScriptHost.Attached a) {
        Param.Slots slots = slots(a);
        if (slots != null) {
            slots.release(a.script());
        }
    }

    /** 外置全局脚本使用其挂载的 SoA 参数和既有的世界存档。 */
    static void collectServerSettings(ServerSettings.PageBuilder page, ScriptHost host, @Nullable String dimension) {
        for (ScriptHost.Attached attached : host.attached) {
            var type = attached.type();
            if (!ScriptLibrary.SERVER.equals(type.origin)) continue;
            var name = Component.translatableWithFallback("script." + type.name, type.name);
            Component section = dimension == null ? name : Component.translatable("config.gdynworld.server.backend.script_dimension", name, dimension);
            if (type.multi) {
                section = Component.translatable("config.gdynworld.server.backend.script_instance", section, attached.rec().id);
            }
            for (Def definition : type.params) {
                if (definition.param() == null) continue;
                try {
                    expose(page, attached, section, definition);
                } catch (RuntimeException e) {
                    ScriptRuntime.LOGGER.warn("Could not expose script parameter {}:{}", type.id, definition.name(), e);
                }
            }
        }
    }

    private static void expose(ServerSettings.PageBuilder page, ScriptHost.Attached attached, Component section, Def def) {
        var script = attached.script();
        String key = "gdynworld:script/" + attached.rec().id + "/" + def.name();
        Component label = Component.translatableWithFallback(def.label(), def.name());
        switch (def.param()) {
            case Param.Bool param -> page.boolField(key, section, label, null, false,
                    server -> param.get(script), (server, value) -> param.set(script, value));
            case Param.Int param -> page.intField(key, section, label, null, (int) Math.ceil(def.min()), (int) Math.floor(def.max()),
                    Math.max(1, (int) def.step()), false, server -> param.get(script), (server, value) -> param.set(script, value));
            case Param.Dbl param -> page.doubleField(key, section, label, null, def.min(), def.max(), def.step(), false,
                    server -> param.get(script), (server, value) -> param.set(script, value));
            case Param.Choice<?> param -> {
                var values = param.get(script).getDeclaringClass().getEnumConstants();
                var options = java.util.Arrays.stream(values).map(Enum::name).toList();
                page.enumField(key, section, label, null, options, false, server -> param.text(script),
                        (server, value) -> param.setNumber(script, options.indexOf(value)));
            }
            case null, default -> { }
        }
    }

    // ---- 面板的状态 ----

    /** 给客户端的一个参数（{@code state}：0 能用，1 变灰，隐藏的不发）。 */
    public record State(String key, int kind, String label, double value, String text, double min, double max, double step, int state,
                 String reason) {
        static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(
                (buf, s) -> {
                    buf.writeUtf(s.key, 256);
                    buf.writeByte(s.kind);
                    buf.writeUtf(s.label, 256);
                    buf.writeDouble(s.value);
                    buf.writeUtf(s.text, 128);
                    buf.writeDouble(s.min);
                    buf.writeDouble(s.max);
                    buf.writeDouble(s.step);
                    buf.writeByte(s.state);
                    buf.writeUtf(s.reason, 256);
                },
                buf -> new State(buf.readUtf(256), buf.readByte(), buf.readUtf(256), buf.readDouble(), buf.readUtf(128),
                        buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readByte(), buf.readUtf(256)));
    }

    static List<State> states(ScriptHost host) {
        List<State> out = new ArrayList<>();
        for (ScriptHost.Attached a : host.attached) {
            for (Def d : a.type().params) {
                try {
                    Usable u = d.param() != null ? d.param().usable(a.script(), host.owner) : Usable.READY;
                    if (u == null || u.isHidden()) {
                        continue;
                    }
                    double v = d.param() != null ? d.param().number(a.script()) : 0;
                    String text = d.param() != null ? d.param().text(a.script()) : "";
                    out.add(new State(key(a, d), d.kind(), d.label(), v, text, d.min(), d.max(), d.step(),
                            u.isReady() ? 0 : 1, u.reason()));
                } catch (Throwable t) {
                    // 脚本自己的问题：这一项不显示
                }
            }
        }
        return out;
    }

    // ---- 玩家改值 / 按按钮 ----

    /** 改一个参数（按 key 找），会按范围和步长修正，并存档。返回改没改成。 */
    static boolean set(ScriptHost host, String key, double value) {
        for (ScriptHost.Attached a : host.attached) {
            for (Def d : a.type().params) {
                if (!key(a, d).equals(key) || d.param() == null || !usable(a, d, host.owner)) {
                    continue;
                }
                d.param().setNumber(a.script(), value);   // 写这一列，并写回挂载实例的存档
                if (host.owner instanceof BuildingInstance b && b.level() != null) {
                    com.gaodynasty.gdynworld.internal.building.BuildingManager.get(b.level()).setDirty();
                }
                return true;
            }
        }
        return false;
    }

    /** 按一个按钮。 */
    static boolean press(ScriptHost host, String key) {
        for (ScriptHost.Attached a : host.attached) {
            for (Def d : a.type().params) {
                if (key(a, d).equals(key) && d.button() != null && usable(a, d, host.owner)) {
                    try {
                        d.button().invoke(a.script(), host.owner);
                        return true;
                    } catch (Throwable t) {
                        return false;
                    }
                }
            }
        }
        return false;
    }

    private static boolean usable(ScriptHost.Attached a, Def d, Object owner) {
        try {
            if (d.param() != null) {
                return d.param().usable(a.script(), owner).isReady();
            }
            return true;   // 按钮：点了由方法自己判断
        } catch (Throwable t) {
            return false;
        }
    }
}
