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
    /** {@code path}：写在组件里的（{@link ScriptInherit.PartRef}），名字前面带组件名（{@code ammo.mag}）。 */
    record Def(String name, int kind, @Nullable Param<?> param, @Nullable Method button, String label, double min, double max,
               double step, int order, Field @Nullable [] path) {
        Def(String name, int kind, @Nullable Param<?> param, @Nullable Method button, String label, double min, double max, double step, int order) {
            this(name, kind, param, button, label, min, max, step, order, null);
        }

        Def in(ScriptInherit.PartRef part) {
            return new Def(part.name() + "." + name, kind, param, button, label, min, max, step, order, part.path());
        }
    }

    /** 这一项实际读写的对象：脚本本身，或者它所在的组件。 */
    private static Object holder(ScriptHost.Attached a, Def d) {
        return ScriptInherit.target(a.script(), d.path());
    }

    private ScriptParams() {}

    /**
     * 读一个脚本类里的参数和按钮，基类（见 {@link ScriptInherit}）里的也算。
     * 一个脚本家族（基类和它的所有子类）共用一张槽位表：基类代码里的句柄对任何子类实例都是一次数组读，
     * 子类自己的参数在后面加列。参数的显示名按声明它的那个类找语言键，基类写一次所有子类通用。
     */
    static List<Def> parse(Class<?> cls, Class<?> owner) throws ReflectiveOperationException {
        List<Def> out = new ArrayList<>();
        List<Param<?>> handles = new ArrayList<>();
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (Field f : ScriptInherit.fieldsBaseFirst(cls)) {
            if (!isHandle(f)) {
                continue;
            }
            f.setAccessible(true);
            Param<?> p = (Param<?>) f.get(null);
            if (p == null || p.definitionOwned()) {
                continue;
            }
            if (!ids.add(p.id())) {
                throw new IllegalArgumentException("Param id \"" + p.id() + "\" is declared twice in " + cls.getSimpleName()
                        + " or its base classes (a subclass cannot redeclare a base parameter; override a method for per-subclass values)");
            }
            handles.add(p);
            String script = f.getDeclaringClass().getSimpleName();
            p.bindStoreKey(script);
            p.declaredIn(f.getDeclaringClass());
            out.add(new Def(p.id(), p.kind(), p, null, label(p.label(), script, p.id()), p.min(), p.max(), p.stepSize(), p.sortOrder()));
        }
        if (!handles.isEmpty()) {
            Param.Slots table = null;   // 家族里先解析的那个类已经建过表就接着用
            for (Param<?> p : handles) {
                if (p.slotTable() != null) { table = p.slotTable(); break; }
            }
            if (table == null) {
                new Param.Slots(handles.toArray(new Param<?>[0]));
            } else {
                for (Param<?> p : handles) table.add(p);
            }
        }
        for (Method m : ScriptInherit.methods(cls, mm -> mm.isAnnotationPresent(Button.class))) {
            Button b = m.getAnnotation(Button.class);
            checkButton(m, owner);
            m.setAccessible(true);
            out.add(new Def(m.getName(), 3, null, m, label(b.label(), m.getDeclaringClass().getSimpleName(), m.getName()), 0, 0, 1, b.order()));
        }
        out.sort(Comparator.comparingInt(Def::order).thenComparing(Def::name));
        return List.copyOf(out);
    }

    /** 这个字段是不是参数句柄；是但写得不对就报错。 */
    static boolean isHandle(Field f) {
        if (!Param.class.isAssignableFrom(f.getType())) return false;
        if (!Modifier.isStatic(f.getModifiers()) || !Modifier.isFinal(f.getModifiers())) {
            throw new IllegalArgumentException("Param " + f.getName() + " must be a static final handle (Param.integer(...) …)");
        }
        return true;
    }

    static void checkButton(Method m, Class<?> owner) {
        if (m.getParameterCount() != 1 || !m.getParameterTypes()[0].isAssignableFrom(owner)) {
            throw new IllegalArgumentException("@Button method " + m.getName() + " must take one " + owner.getSimpleName());
        }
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

    /** 挂上时：脚本和它的每个组件各分一个槽位，填默认值，再用存档里的值覆盖（组件的存档在 params 里按组件名分开）。 */
    static void restore(ScriptHost.Attached a, Object owner) {
        if (a.type().params.isEmpty()) return;
        Runnable dirty = owner instanceof net.minecraft.server.MinecraftServer server ? ScriptState.get(server)::setDirty : null;
        java.util.Set<Object> done = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Def d : a.type().params) {
            if (d.param() == null || d.param().slotTable() == null) continue;
            Object h = holder(a, d);
            if (!done.add(h)) continue;
            net.minecraft.nbt.CompoundTag save = a.rec().params;
            if (d.path() != null && d.path().length > 0) {
                String part = d.name().substring(0, d.name().lastIndexOf('.'));
                net.minecraft.nbt.CompoundTag sub = save.getCompound(part);
                save.put(part, sub);
                save = sub;
            }
            d.param().slotTable().attach(h, save, dirty);
        }
    }

    /** 摘掉时：槽位空出来。 */
    static void release(ScriptHost.Attached a) {
        for (Def d : a.type().params) {
            if (d.param() != null && d.param().slotTable() != null) {
                d.param().slotTable().release(holder(a, d));
            }
        }
    }

    /** 外置全局脚本使用其挂载的 SoA 参数和既有的世界存档。 */
    static void collectServerSettings(ServerSettings.PageBuilder page, ScriptHost host, @Nullable String dimension) {
        for (ScriptHost.Attached attached : host.attached) {
            var type = attached.type();
            if (!ScriptLibrary.external(type.origin)) continue;
            var name = Component.translatableWithFallback("script." + type.name, type.name);
            Component section = dimension == null ? name : Component.translatable("config.gdynworld.server.backend.script_dimension", name, dimension);
            if (type.multi) {
                section = Component.translatable("config.gdynworld.server.backend.script_instance", section, attached.rec().id);
            }
            for (Def definition : type.params) {
                if (definition.param() == null || definition.param().scope() != Param.Scope.MOUNT) continue;
                try {
                    expose(page, attached, section, definition);
                } catch (RuntimeException e) {
                    ScriptRuntime.LOGGER.warn("Could not expose script parameter {}:{}", type.id, definition.name(), e);
                }
            }
        }
    }

    /** 全服参数（{@link Param#global}）：所有加载了的脚本里声明的，每个一项，按脚本分节。 */
    static void collectGlobalSettings(ServerSettings.PageBuilder page, java.util.Collection<ScriptType> types) {
        java.util.Set<Param<?>> done = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (ScriptType type : types) {
            Component section = Component.translatableWithFallback("script." + type.name, type.name);
            for (Def def : type.params) {
                Param<?> param = def.param();
                if (param == null || param.scope() != Param.Scope.GLOBAL || !done.add(param)) continue;
                String key = "gdynworld:script_global/" + param.storeKey();
                Component label = Component.translatableWithFallback(def.label(), def.name());
                Component hint = hintOf(param);
                try {
                    switch (param) {
                        case Param.Bool p -> page.boolField(key, section, label, hint, false, server -> p.get(), (server, v) -> p.set(v));
                        case Param.Int p -> page.intField(key, section, label, hint, (int) Math.ceil(def.min()), (int) Math.floor(def.max()),
                                Math.max(1, (int) def.step()), false, server -> p.get(), (server, v) -> p.set(v));
                        case Param.Dbl p -> page.doubleField(key, section, label, hint, def.min(), def.max(), def.step(), false,
                                server -> p.get(), (server, v) -> p.set(v));
                        case Param.Choice<?> p -> {
                            var options = java.util.Arrays.stream(p.get().getDeclaringClass().getEnumConstants()).map(Enum::name).toList();
                            page.enumField(key, section, label, hint, options, false, server -> p.get().name(),
                                    (server, v) -> p.setGlobalNumber(options.indexOf(v)));
                        }
                        default -> { }
                    }
                } catch (RuntimeException e) {
                    ScriptRuntime.LOGGER.warn("Could not expose global script parameter {}", param.storeKey(), e);
                }
            }
        }
    }

    private static @Nullable Component hintOf(Param<?> param) {
        return param.hint().isEmpty() ? null : Component.translatableWithFallback(param.hint(), param.hint());
    }

    private static void expose(ServerSettings.PageBuilder page, ScriptHost.Attached attached, Component section, Def def) {
        var script = holder(attached, def);
        String key = "gdynworld:script/" + attached.rec().id + "/" + def.name();
        Component label = Component.translatableWithFallback(def.label(), def.name());
        Component hint = def.param() != null ? hintOf(def.param()) : null;
        switch (def.param()) {
            case Param.Bool param -> page.boolField(key, section, label, hint, false,
                    server -> param.get(script), (server, value) -> param.set(script, value));
            case Param.Int param -> page.intField(key, section, label, hint, (int) Math.ceil(def.min()), (int) Math.floor(def.max()),
                    Math.max(1, (int) def.step()), false, server -> param.get(script), (server, value) -> param.set(script, value));
            case Param.Dbl param -> page.doubleField(key, section, label, hint, def.min(), def.max(), def.step(), false,
                    server -> param.get(script), (server, value) -> param.set(script, value));
            case Param.Choice<?> param -> {
                var values = param.get(script).getDeclaringClass().getEnumConstants();
                var options = java.util.Arrays.stream(values).map(Enum::name).toList();
                page.enumField(key, section, label, hint, options, false, server -> param.text(script),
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

    /** 面板上显示的：挂载实例的参数、按钮，和看的人自己的（{@link Param#perPlayer}）。物品上的、全服的不在这里。 */
    static List<State> states(ScriptHost host, @Nullable net.minecraft.world.entity.player.Player viewer) {
        List<State> out = new ArrayList<>();
        for (ScriptHost.Attached a : host.attached) {
            for (Def d : a.type().params) {
                Param.Scope scope = d.param() != null ? d.param().scope() : Param.Scope.MOUNT;
                if (scope == Param.Scope.ITEM || scope == Param.Scope.GLOBAL || scope == Param.Scope.PLAYER && viewer == null) {
                    continue;
                }
                try {
                    Usable u = d.param() != null ? d.param().usable(holder(a, d), host.owner) : Usable.READY;
                    if (u == null || u.isHidden()) {
                        continue;
                    }
                    double v = d.param() == null ? 0 : scope == Param.Scope.PLAYER ? d.param().numberFor(viewer) : d.param().number(holder(a, d));
                    String text = d.param() == null ? "" : scope == Param.Scope.PLAYER
                            ? (d.param().get(viewer) instanceof Enum<?> en ? en.name() : "") : d.param().text(holder(a, d));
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
    static boolean set(ScriptHost host, String key, double value, @Nullable net.minecraft.world.entity.player.Player player) {
        for (ScriptHost.Attached a : host.attached) {
            for (Def d : a.type().params) {
                if (!key(a, d).equals(key) || d.param() == null || !usable(a, d, host.owner)) {
                    continue;
                }
                switch (d.param().scope()) {
                    case MOUNT -> d.param().setNumber(holder(a, d), value);   // 写这一列，并写回挂载实例的存档
                    case PLAYER -> {
                        if (player == null) return false;
                        d.param().setNumberFor(player, value);                // 改的是改的人自己的
                    }
                    default -> { return false; }
                }
                if (host.owner instanceof BuildingInstance b && b.level() != null) {
                    com.gaodynasty.gdynworld.internal.building.BuildingManager.get(b.level()).setDirty();
                    com.gaodynasty.gdynworld.api.script.SupplyDemand.touch(b);   // 参数可能改了转换（想做几次、开没开）
                } else if (host.owner instanceof com.gaodynasty.gdynworld.internal.npc.GdynNpc npc) {
                    com.gaodynasty.gdynworld.api.script.SupplyDemand.touch(npc);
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
                        d.button().invoke(holder(a, d), host.owner);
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
                return d.param().usable(holder(a, d), owner).isReady();
            }
            return true;   // 按钮：点了由方法自己判断
        } catch (Throwable t) {
            return false;
        }
    }
}
