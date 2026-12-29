package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.ScriptDef;
import net.minecraft.world.entity.LivingEntity;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.Replace;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * NPC 原版回调的钩子。
 * <ul>
 *   <li>能挂的回调在这里登记（{@link #register}），每个有一个编号。NPC 实体覆盖这个回调，调 {@link #call}：
 *       没有钩子时直接走原来的实现（一次判空），有就按优先级走钩子链。</li>
 *   <li>脚本里写 {@code @Before("hurt")} 等。规则、维度脚本的钩子对所有 NPC（维度：这个维度的）生效，NPC 脚本的只对它挂着的 NPC。</li>
 *   <li>新的回调按同一个模板加：这里 {@code register} 一行，NPC 实体里覆盖一个方法（见 {@code GdynNpc} 里的现成例子）。</li>
 * </ul>
 */
public final class Hooks {
    /** 一个能挂钩子的原版回调。 */
    public record Spec(int id, String name, Class<?>[] params, Class<?> returns) {}

    private static final List<Spec> SPECS = new ArrayList<>();

    private Hooks() {}

    /** 每个回调最低在哪一层的实体上有入口：NPC（只有 GdynNpc 的重写）、MOB（{@code Mob} 上的 mixin）、LIVING（{@code LivingEntity} 上的 mixin）。 */
    private static final List<ScriptType.Kind> LAYER = new ArrayList<>();

    /** 登记一个能挂钩子的回调（NPC 实体的类初始化时调）。同名同参数的登记过就返回原来的编号（原版生物的入口和 NPC 的共用一个编号）。 */
    public static synchronized int register(String name, Class<?> returns, Class<?>... params) {
        for (Spec s : SPECS) {
            if (s.name.equals(name) && Arrays.equals(s.params, params) && s.returns == returns) {
                return s.id;
            }
        }
        Spec s = new Spec(SPECS.size(), name, params, returns);
        SPECS.add(s);
        LAYER.add(ScriptType.Kind.NPC);
        return s.id;
    }

    /** 登记一个所有 {@code LivingEntity}（{@code mob = false}）或所有 {@code Mob}（{@code mob = true}）都有入口的回调。 */
    public static synchronized int registerVanilla(boolean mob, String name, Class<?> returns, Class<?>... params) {
        int id = register(name, returns, params);
        LAYER.set(id, mob ? ScriptType.Kind.MOB : ScriptType.Kind.LIVING);
        return id;
    }

    /** 这个回调在这一层的实体上有没有入口。 */
    static boolean available(int id, ScriptType.Kind layer) {
        ScriptType.Kind at = LAYER.get(id);
        return switch (layer) {
            case NPC, RULE, DIMENSION -> true;
            case MOB -> at == ScriptType.Kind.MOB || at == ScriptType.Kind.LIVING;
            default -> at == ScriptType.Kind.LIVING;
        };
    }

    public static int count() {
        return SPECS.size();
    }

    /** 按名字和参数类型找回调。{@code params} 为空时名字必须唯一。 */
    @Nullable
    static Spec find(String name, Class<?>[] params) {
        Spec found = null;
        for (Spec s : SPECS) {
            if (!s.name.equals(name)) {
                continue;
            }
            if (params.length > 0 && !Arrays.equals(params, s.params)) {
                continue;
            }
            if (found != null) {
                throw new IllegalArgumentException("hook target " + name + " is overloaded; give params = {...}");
            }
            found = s;
        }
        return found;
    }

    /** 能挂的回调名。 */
    static synchronized java.util.Set<String> names() {
        java.util.Set<String> out = new java.util.TreeSet<>();
        for (Spec s : SPECS) out.add(s.name);
        return out;
    }

    // ---- 钩子的定义（解析脚本类时得到）----

    enum Op { BEFORE, AFTER, AROUND, REPLACE, REMOVE }

    /** 脚本类里的一个钩子方法。 */
    /** {@code target} 是原版回调（钩子）；{@code key} 是脚本改写的点（改写）。两者只有一个。 */
    /** {@code path}：写在组件里的（{@link ScriptInherit.PartRef}），回调发给那个组件对象。 */
    record Def(Op op, @Nullable Spec target, String key, @Nullable Method method, int priority,
               @Nullable ScriptDef.Hook callback, java.lang.reflect.Field @Nullable [] path, @Nullable ScriptInvoker invoker) {
        Def(Op op, Spec target, String key, Method method, int priority, ScriptDef.Hook callback,
            java.lang.reflect.Field[] path) {
            this(op, target, key, method, priority, callback, path, ScriptInvoker.hook(method));
        }

        Def(Op op, Spec target, String key, Method method, int priority) {
            this(op, target, key, method, priority, null, null);
        }

        Def(Op op, Spec target, String key, Method method, int priority, ScriptDef.Hook callback) {
            this(op, target, key, method, priority, callback, null);
        }

        Def in(ScriptInherit.PartRef part) {
            return new Def(op, target, key, method, priority, callback, part.path(), invoker);
        }
    }

    static Def defined(ScriptDef.Hook hook, ScriptType.Kind layer) {
        Spec spec = find(hook.name(), new Class<?>[0]);
        if (spec == null || !available(spec.id(), layer))
            throw new IllegalArgumentException("Unavailable " + layer + " hook: " + hook.name());
        return new Def(Op.valueOf(hook.op().name()), spec, "", null, hook.priority(), hook);
    }

    static boolean annotated(Method m) {
        return m.isAnnotationPresent(Before.class) || m.isAnnotationPresent(After.class) || m.isAnnotationPresent(Around.class)
                || m.isAnnotationPresent(Replace.class) || m.isAnnotationPresent(com.gaodynasty.gdynworld.api.script.Remove.class);
    }

    /** 解析脚本类里挂原版回调的钩子方法（值里不带 # 的）。签名不对直接报错。 */
    static List<Def> parse(Class<?> cls, ScriptType.Kind kind) {
        List<Def> out = new ArrayList<>();
        for (Method m : ScriptInherit.methods(cls, Hooks::annotated)) {
            Def d = parse(m, kind);
            if (d != null) out.add(d);
        }
        return out;
    }

    /** 一个方法挂的原版回调；它是改写别的脚本的，返回 null。 */
    @Nullable
    static Def parse(Method m, ScriptType.Kind kind) {
        Class<?> host = switch (kind) {
            case PLAYER -> net.minecraft.server.level.ServerPlayer.class;
            case MOB -> net.minecraft.world.entity.Mob.class;
            case LIVING -> net.minecraft.world.entity.LivingEntity.class;
            default -> GdynNpc.class;   // NPC 脚本，以及规则 / 维度脚本（它们的回调钩子作用在 NPC 上）
        };
        Op op;
        String value;
        Class<?>[] params;
        int priority;
        if (m.getAnnotation(Before.class) instanceof Before a) {
            op = Op.BEFORE; value = a.value(); params = a.params(); priority = a.priority();
        } else if (m.getAnnotation(After.class) instanceof After a) {
            op = Op.AFTER; value = a.value(); params = a.params(); priority = a.priority();
        } else if (m.getAnnotation(Around.class) instanceof Around a) {
            op = Op.AROUND; value = a.value(); params = a.params(); priority = a.priority();
        } else if (m.getAnnotation(Replace.class) instanceof Replace a) {
            op = Op.REPLACE; value = a.value(); params = a.params(); priority = a.priority();
        } else {
            return null;
        }
        if (value.contains("#") || value.contains(":")) {
            return null; // 改写别的脚本（编译期），不在这里
        }
        Spec target = find(value, params);
        if (target == null) {
            throw new IllegalArgumentException("@" + op + "(\"" + value + "\"): no such hookable callback on NPCs");
        }
        if (!available(target.id, kind)) {
            throw new IllegalArgumentException("@" + op + "(\"" + value + "\"): only NPCs have this callback; "
                    + "write it in an NpcScript (" + kind + " scripts can use the callbacks listed for their layer in the README)");
        }
        check(m, op, target, host);
        m.setAccessible(true);
        return new Def(op, target, "", m, priority);
    }

    /**
     * 解析脚本类里改写别的脚本的方法（值里带 # 的，加上 {@code @Remove}）。第一个参数是宿主（改写生效的那个 NPC / 建筑 / 服务器 / 维度）。
     */
    static List<Def> parsePatches(Class<?> cls) {
        List<Def> out = new ArrayList<>();
        for (Method m : ScriptInherit.methods(cls, Hooks::annotated)) {
            Def d = parsePatch(m);
            if (d != null) out.add(d);
        }
        return out;
    }

    /** 一个方法改写的点；它挂的是原版回调，返回 null。 */
    @Nullable
    static Def parsePatch(Method m) {
        Op op;
        String value;
        com.gaodynasty.gdynworld.api.script.At at;
        int priority;
        if (m.getAnnotation(Before.class) instanceof Before a) {
            op = Op.BEFORE; value = a.value(); at = a.at(); priority = a.priority();
        } else if (m.getAnnotation(After.class) instanceof After a) {
            op = Op.AFTER; value = a.value(); at = a.at(); priority = a.priority();
        } else if (m.getAnnotation(Around.class) instanceof Around a) {
            op = Op.AROUND; value = a.value(); at = a.at(); priority = a.priority();
        } else if (m.getAnnotation(Replace.class) instanceof Replace a) {
            op = Op.REPLACE; value = a.value(); at = a.at(); priority = a.priority();
        } else if (m.getAnnotation(com.gaodynasty.gdynworld.api.script.Remove.class) instanceof com.gaodynasty.gdynworld.api.script.Remove a) {
            op = Op.REMOVE; value = a.value(); at = a.at(); priority = a.priority();
        } else {
            return null;
        }
        boolean tree = value.startsWith("tree:");   // 行为树节点包装
        if (!value.contains("#") && !tree) {
            return null;
        }
        Class<?>[] p = m.getParameterTypes();
        boolean ok = switch (op) {
            case BEFORE, REPLACE -> p.length == 2 && p[1] == Args.class;
            case AFTER -> (p.length == 2 || p.length == 3) && p[1] == Args.class;
            case AROUND -> p.length == 2 && p[1] == Orig.class;
            case REMOVE -> p.length <= 1 && (m.getReturnType() == void.class || m.getReturnType() == boolean.class);
        };
        if (!ok) {
            throw new IllegalArgumentException("@" + op + "(\"" + value + "\") on " + m.getName() + ": wrong signature, must take " + switch (op) {
                case BEFORE, REPLACE -> "(owner, Args)";
                case AFTER -> "(owner, Args) or (owner, Args, result)";
                case AROUND -> "(owner, Orig<...>)";
                case REMOVE -> "(owner) and return void or boolean";
            });
        }
        m.setAccessible(true);
        String key = tree ? value : ScriptRewriter.keyOf(value, at.call(), at.step(), at.ordinal(), op == Op.REMOVE);
        return new Def(op, null, key, m, priority);
    }

    private static void check(Method m, Op op, Spec t, Class<?> host) {
        Class<?>[] p = m.getParameterTypes();
        boolean ok = p.length >= 2 && p[0].isAssignableFrom(host);
        boolean isVoid = t.returns == void.class;
        switch (op) {
            case BEFORE -> ok &= p.length == 2 && p[1] == Args.class;
            case AFTER -> ok &= isVoid ? p.length == 2 && p[1] == Args.class
                    : p.length == 3 && p[1] == Args.class && box(p[2]) == box(t.returns) && box(m.getReturnType()) == box(t.returns);
            case AROUND -> ok &= p.length == 2 && p[1] == Orig.class && (isVoid || box(m.getReturnType()) == box(t.returns));
            case REPLACE -> ok &= p.length == 2 && p[1] == Args.class && (isVoid || box(m.getReturnType()) == box(t.returns));
        }
        if (!ok) {
            String back = isVoid || op == Op.BEFORE ? "" : t.returns.getSimpleName() + " ";
            throw new IllegalArgumentException("@" + op + "(\"" + t.name + "\") on " + m.getName() + ": wrong signature, must be " + back + m.getName() + "("
                    + host.getSimpleName() + ", " + (op == Op.AROUND ? "Orig<...>" : "Args") + (op == Op.AFTER && !isVoid ? ", " + back.trim() : "") + ")");
        }
    }

    private static Class<?> box(Class<?> c) {
        if (!c.isPrimitive()) {
            return c;
        }
        return c == boolean.class ? Boolean.class : c == int.class ? Integer.class : c == float.class ? Float.class
                : c == double.class ? Double.class : c == long.class ? Long.class : c == void.class ? Void.class : c;
    }

    // ---- 钩子链 ----

    /** 一个回调上按优先级排好的钩子（下标 0 是最外层）。 */
    public static final class Chain {
        private final Link[] links;

        Chain(Link[] links) {
            this.links = links;
        }

        /** {@code @Remove}：最外层（优先级最高）的决定。 */
        boolean removeDecision(Object owner) {
            Method m = links[0].def.method();
            try {
                ScriptInvoker invoker = links[0].def.invoker();
                Object r = invoker.arity == 0 ? invoker.call(links[0].script) : invoker.call(links[0].script, owner);
                return m.getReturnType() != boolean.class || (Boolean) r;
            } catch (ReflectiveOperationException e) {
                return false;
            }
        }

        Object run(int i, Object self, Object[] args, Function<Object[], Object> orig) {
            return dispatch(i, self, args, orig);
        }

        @SuppressWarnings("unchecked")
        private Object dispatch(int i, Object self, Object[] args, Object orig) {
            if (i == links.length) {
                if (orig instanceof Void0 action) { action.run((GdynNpc)self); return null; }
                if (orig instanceof Bool0 test) return test.run((GdynNpc)self);
                if (orig instanceof Double0 value) return value.run((GdynNpc)self);
                return ((Function<Object[], Object>)orig).apply(args);
            }
            Link l = links[i];
            var callback = l.def.callback();
            try {
                switch (l.def.op()) {
                    case BEFORE -> {
                        Args a = new Args(args);
                        try (var span = CallbackProfiler.enter(l.script.getClass(), l.def.op().name(), l.def.key())) {
                            if (callback != null) callback.invoke().apply((ScriptBase) l.script, (LivingEntity) self, a, null);
                            else l.def.invoker().call(l.script, self, a);
                        }
                        return a.cancelled() ? a.result() : dispatch(i + 1, self, a.values(), orig);
                    }
                    case AFTER -> {
                        Object r = dispatch(i + 1, self, args, orig);
                        try (var span = CallbackProfiler.enter(l.script.getClass(), l.def.op().name(), l.def.key())) {
                            if (callback != null) return callback.invoke().apply((ScriptBase) l.script, (LivingEntity) self, new Args(args), r);
                            if (l.def.invoker().arity == 3) {
                                return l.def.invoker().call(l.script, self, new Args(args), r);   // 能改返回值
                            }
                            l.def.invoker().call(l.script, self, new Args(args));                // void 目标
                            return r;
                        }
                    }
                    case AROUND -> {
                        Args a = new Args(args);
                        Orig<Object> next = new Orig<>() {
                            @Override public Object call() { return dispatch(i + 1, self, a.values(), orig); }
                            @Override public Object call(Object... newArgs) { return dispatch(i + 1, self, newArgs, orig); }
                            @Override public Args args() { return a; }
                        };
                        try (var span = CallbackProfiler.enter(l.script.getClass(), l.def.op().name(), l.def.key())) {
                            if (callback != null) return callback.around().apply((ScriptBase) l.script, (LivingEntity) self, next);
                            return l.def.invoker().call(l.script, self, next);
                        }
                    }
                    default -> {
                        try (var span = CallbackProfiler.enter(l.script.getClass(), l.def.op().name(), l.def.key())) {
                            if (callback != null) return callback.invoke().apply((ScriptBase) l.script, (LivingEntity) self, new Args(args), null);
                            return l.def.invoker().call(l.script, self, new Args(args));
                        }
                    }
                }
            } catch (InvocationTargetException e) {
                throw e.getCause() instanceof RuntimeException re ? re : new RuntimeException(e.getCause());
            }
        }
    }

    /** 链上一环：哪个钩子、哪个脚本对象，加排序用的键。 */
    record Link(Def def, Object script, int kindRank, int originRank, int order) {}

    /** 按优先级排好链（外层在前），同一点多个 Replace 只留最外层。脚本改写的点也用它。 */
    static Chain chainOf(List<Link> links) {
        links.sort(Comparator.<Link>comparingInt(l -> -l.kindRank).thenComparingInt(l -> -l.originRank)
                .thenComparingInt(l -> -l.def.priority()).thenComparingInt(Link::order));
        List<Link> kept = new ArrayList<>();
        boolean replaced = false;
        for (Link l : links) {
            if (l.def.op() == Op.REPLACE) {
                if (replaced) continue;
                replaced = true;
            }
            kept.add(l);
        }
        return new Chain(kept.toArray(new Link[0]));
    }

    private static final Object[] EMPTY = new Object[0];
    @FunctionalInterface public interface Void0 { void run(GdynNpc npc); }
    @FunctionalInterface public interface Bool0 { boolean run(GdynNpc npc); }

    public static void callVoid0(GdynNpc self, int id, Void0 action) {
        Chain c = self.hookChains == null ? null : (Chain)self.hookChains[id];
        if (c == null) action.run(self);
        else c.dispatch(0, self, EMPTY, action);
    }

    public static boolean callBool0(GdynNpc self, int id, Bool0 test) {
        Chain c = self.hookChains == null ? null : (Chain)self.hookChains[id];
        return c == null ? test.run(self) : (Boolean)c.dispatch(0, self, EMPTY, test);
    }

    @FunctionalInterface public interface Double0 { double run(GdynNpc npc); }
    public static double callDouble0(GdynNpc self, int id, Double0 value) {
        Chain c = self.hookChains == null ? null : (Chain)self.hookChains[id];
        return c == null ? value.run(self) : (Double)c.dispatch(0, self, EMPTY, value);
    }

    /** NPC 实体的回调里调：有钩子走链，没有走原来的实现。 */
    @SuppressWarnings("unchecked")
    public static <R> R call(GdynNpc self, int id, Object[] args, Function<Object[], Object> orig) {
        Chain c = self.hookChains == null ? null : (Chain) self.hookChains[id];
        return (R) (c == null ? orig.apply(args) : c.run(0, self, args, orig));
    }

    /** 外层在前：规则 > 维度 > 实体自己挂的（实体的四层脚本同级，按挂载顺序）。 */
    static int kindRank(ScriptType.Kind k) {
        return k.entity() ? 0 : k.ordinal();
    }

    /** 原版 / 模组生物、玩家的入口（{@code LivingEntity} / {@code Mob} 上的 mixin）里调：有钩子走链，没有走原来的实现。 */
    @SuppressWarnings("unchecked")
    public static <R> R callOn(net.minecraft.world.entity.LivingEntity self, Object[] chains, int id, Object[] args, Function<Object[], Object> orig) {
        Chain c = id < chains.length ? (Chain) chains[id] : null;
        return (R) (c == null ? orig.apply(args) : c.run(0, self, args, orig));
    }

    /** Bind all active attachments into one ordered chain per target. */
    @Nullable
    static Object[] table(List<ScriptHost> hosts) {
        Map<Integer, List<Link>> per = new HashMap<>();
        for (ScriptHost h : hosts) {
            if (h == null) {
                continue;
            }
            for (int order = 0; order < h.attached.size(); order++) {
                ScriptHost.Attached a = h.attached.get(order);
                for (Def d : a.type().hookDefs) {
                    per.computeIfAbsent(d.target().id(), id -> new ArrayList<>())
                            .add(new Link(d, ScriptInherit.target(a.script(), d.path()), kindRank(a.type().kind), originRank(a.type().origin), order));
                }
            }
        }
        if (per.isEmpty()) {
            return null;
        }
        Comparator<Link> outerFirst = Comparator.<Link>comparingInt(l -> -l.kindRank)
                .thenComparingInt(l -> -l.originRank)
                .thenComparingInt(l -> -l.def.priority())
                .thenComparingInt(Link::order);
        Object[] table = new Object[count()];
        for (var entry : per.entrySet()) {
            List<Link> links = entry.getValue();
            links.sort(outerFirst);
            boolean replaced = false;
            List<Link> kept = new ArrayList<>();
            for (Link l : links) {
                if (l.def.op() == Op.REPLACE) {
                    if (replaced) {
                        continue; // 被更外层的替换覆盖
                    }
                    replaced = true;
                }
                kept.add(l);
            }
            table[entry.getKey()] = new Chain(kept.toArray(new Link[0]));
        }
        return table;
    }

    /** 来源的优先级：脚本包 &gt; 附属 &gt; 本体。 */
    static int originRank(String origin) {
        return origin.equals(ScriptLibrary.CORE) ? 0 : ScriptLibrary.external(origin) ? 2 : 1;
    }
}
