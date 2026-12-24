package com.gaodynasty.gdynworld.internal.uikit.net;

import com.gaodynasty.gdynworld.api.ui.Synced;
import com.gaodynasty.gdynworld.api.ui.UiAction;
import com.gaodynasty.gdynworld.api.ui.UiSession;
import com.gaodynasty.gdynworld.api.ui.UiSession.Reason;
import com.mojang.logging.LogUtils;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * 服务端开着的界面会话。只在服务端主线程用。
 * 客户端发来的一律不信：编号要是发给这个玩家的，动作要是 {@link UiAction} 声明过的，参数类型要一样。
 */
public final class SessionTable {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int PER_PLAYER = 8;
    /** 平均每刻 4 个动作。按时间算，服务器卡了几刻、几刻的包一起到时不会误伤。 */
    private static final double RATE = 80, BURST = 24;

    private final Map<Integer, Live> all = new LinkedHashMap<>();
    private final Map<UUID, List<Live>> byPlayer = new HashMap<>();
    private final Map<UUID, Budget> budgets = new HashMap<>();
    private final Set<Live> dirty = new LinkedHashSet<>();
    private final LongSupplier nanos;
    private int next, ticks;
    private long warned = Long.MIN_VALUE;

    public SessionTable(LongSupplier nanos) { this.nanos = nanos; }

    private static final class Budget {
        double left = BURST;
        long at;
    }

    public final class Live {
        private final int id;
        private final UUID who;
        private final ServerPlayer player;
        private final UiSession session;
        private final Consumer<CustomPacketPayload> out;
        private final Map<Synced<?>, String> names = new IdentityHashMap<>();
        private final Set<Synced<?>> changed = new LinkedHashSet<>();
        private int ack, size;
        private boolean told, closed;

        private Live(int id, UUID who, ServerPlayer player, UiSession session, Consumer<CustomPacketPayload> out) {
            this.id = id;
            this.who = who;
            this.player = player;
            this.session = session;
            this.out = out;
        }

        public ServerPlayer player() { return player; }
        public int id() { return id; }

        public void checkSize(Synced<?> field, Object next) {
            int now = size - SessionValues.size(field.get()) + SessionValues.size(next);
            if (now > SessionValues.STATE_BYTES) throw new IllegalArgumentException("Session " + session.viewId() + " would hold " + now + " bytes, at most " + SessionValues.STATE_BYTES);
            size = now;
        }

        public void changed(Synced<?> field) {
            if (!names.containsKey(field)) throw new IllegalStateException("synced(...) must be kept in a field of " + session.getClass().getName());
            if (!told) return;   // 初值里会带上
            changed.add(field);
            dirty.add(this);
        }

        public void close(Reason reason) { SessionTable.this.close(this, reason, true); }

        private void flush() {
            Map<String, Object> f = new LinkedHashMap<>();
            for (var s : changed) f.put(names.get(s), s.get());
            changed.clear();
            out.accept(new SessionPackets.Delta(id, ack, f));
        }
    }

    /** 反射结果挂在类自己身上，脚本换代后跟着旧类一起回收。 */
    private record Shape(Map<String, Field> fields, Map<String, Method> actions) {}

    private static final ClassValue<Shape> SHAPES = new ClassValue<>() {
        @Override protected Shape computeValue(Class<?> type) {
            Map<String, Field> fields = new LinkedHashMap<>();
            Map<String, Method> actions = new HashMap<>();
            for (Class<?> c = type; c != UiSession.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getType() != Synced.class || Modifier.isStatic(f.getModifiers())) continue;
                    SessionValues.bytes(f.getName(), SessionValues.NAME_BYTES);
                    if (fields.put(f.getName(), f) != null) throw new IllegalStateException("Two synced fields named " + f.getName() + " in " + type.getName());
                    f.setAccessible(true);
                }
                for (Method m : c.getDeclaredMethods()) {
                    if (!m.isAnnotationPresent(UiAction.class) || m.isBridge()) continue;
                    check(m);
                    m.setAccessible(true);
                    Method known = actions.putIfAbsent(m.getName(), m);
                    if (known != null && !java.util.Arrays.equals(known.getParameterTypes(), m.getParameterTypes())) throw new IllegalStateException("Two @UiAction named " + m.getName() + " in " + type.getName());
                }
            }
            if (fields.size() > SessionValues.FIELDS) throw new IllegalStateException("More than " + SessionValues.FIELDS + " synced fields in " + type.getName());
            return new Shape(fields, actions);
        }
    };

    private static void check(Method m) {
        Type[] t = m.getGenericParameterTypes();
        boolean ok = t.length > 0 && t[0] == ServerPlayer.class && t.length <= SessionValues.ARGS + 1 && !Modifier.isStatic(m.getModifiers());
        for (int i = 1; ok && i < t.length; i++) ok = kind(t[i]) != null;
        if (!ok) throw new IllegalStateException("@UiAction " + m + " must take ServerPlayer first, then at most " + SessionValues.ARGS + " of boolean/int/long/float/double/String/List<String>/List<Integer>");
        SessionValues.bytes(m.getName(), SessionValues.NAME_BYTES);
    }

    /** 参数该收到的类型，不能传的返回 null。 */
    private static Class<?> kind(Type t) {
        if (t == boolean.class || t == Boolean.class) return Boolean.class;
        if (t == int.class || t == Integer.class) return Integer.class;
        if (t == long.class || t == Long.class) return Long.class;
        if (t == float.class || t == Float.class) return Float.class;
        if (t == double.class || t == Double.class) return Double.class;
        if (t == String.class) return String.class;
        return t instanceof ParameterizedType p && p.getRawType() == List.class && (p.getActualTypeArguments()[0] == String.class || p.getActualTypeArguments()[0] == Integer.class) ? List.class : null;
    }

    private static boolean matches(Method m, List<Object> args) {
        Type[] t = m.getGenericParameterTypes();
        if (t.length != args.size() + 1) return false;
        for (int i = 0; i < args.size(); i++) {
            Object a = args.get(i);
            if (!kind(t[i + 1]).isInstance(a)) return false;
            if (a instanceof List<?> l && !l.isEmpty() && ((ParameterizedType) t[i + 1]).getActualTypeArguments()[0] != l.getFirst().getClass()) return false;
        }
        return true;
    }

    public boolean open(UUID who, ServerPlayer player, UiSession session, Consumer<CustomPacketPayload> out) {
        SessionValues.bytes(session.viewId(), SessionValues.VIEW_BYTES);
        Shape shape = SHAPES.get(session.getClass());
        for (Live l : List.copyOf(byPlayer.getOrDefault(who, List.of()))) if (l.session.viewId().equals(session.viewId())) l.close(Reason.REPLACED);
        List<Live> mine = byPlayer.getOrDefault(who, List.of());
        if (mine.size() >= PER_PLAYER) {
            LOGGER.warn("{} already has {} UI sessions open, {} was not opened", who, PER_PLAYER, session.viewId());
            return false;
        }
        Live live = new Live(++next, who, player, session, out);
        int size = 0;
        for (var e : shape.fields.entrySet()) {
            Synced<?> s;
            try {
                s = (Synced<?>) e.getValue().get(session);
            } catch (IllegalAccessException x) {
                throw new IllegalStateException(x);
            }
            if (s == null) throw new IllegalStateException("Synced field " + e.getKey() + " is null in " + session.getClass().getName());
            live.names.put(s, e.getKey());
            size += e.getKey().length() * 3 + 2 + SessionValues.size(s.get());
        }
        if (size > SessionValues.STATE_BYTES) throw new IllegalArgumentException("Session " + session.viewId() + " holds " + size + " bytes, at most " + SessionValues.STATE_BYTES);
        live.size = size;
        session.internalAttach(live);
        all.put(live.id, live);
        byPlayer.computeIfAbsent(who, k -> new ArrayList<>()).add(live);
        try {
            session.internalOpened(player);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("UI session {} failed in onOpen", session.viewId(), e);
            close(live, Reason.ERROR, false);
            return false;
        }
        if (live.closed) return false;   // onOpen 里自己关了
        Map<String, Object> first = new LinkedHashMap<>();
        shape.fields.keySet().forEach(k -> first.put(k, null));
        live.names.forEach((s, name) -> first.put(name, s.get()));
        live.told = true;
        out.accept(new SessionPackets.Open(live.id, session.viewId(), first));
        return true;
    }

    public void action(UUID who, SessionPackets.Action p) {
        Live l = mine(who, p.id());
        if (l == null || p.seq() <= l.ack) return;
        l.ack = p.seq();
        dirty.add(l);
        if (!spend(who)) return;   // 丢掉的也算处理过，客户端收到回音会变回服务端的值
        if (!valid(l)) return;
        Method m = SHAPES.get(l.session.getClass()).actions.get(p.name());
        if (m == null || !matches(m, p.args())) {
            warn("UI session {} refused action {}{} from {}", l.session.viewId(), p.name(), p.args().stream().map(a -> a.getClass().getSimpleName()).toList(), who);
            return;
        }
        Object[] args = new Object[p.args().size() + 1];
        args[0] = l.player;
        for (int i = 1; i < args.length; i++) args[i] = p.args().get(i - 1);
        try {
            m.invoke(l.session, args);
        } catch (InvocationTargetException e) {
            LOGGER.error("UI session {} action {} failed", l.session.viewId(), p.name(), e.getCause());
            l.close(Reason.ERROR);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 客户端说它关了。 */
    public void closed(UUID who, SessionPackets.Close p) {
        Live l = mine(who, p.id());
        if (l == null) return;
        if (p.reason() == Reason.NO_VIEW) warn("{} has no client view for UI session {}", who, l.session.viewId());
        close(l, p.reason() == Reason.NO_VIEW || p.reason() == Reason.ERROR ? p.reason() : Reason.NORMAL, false);
    }

    /** 刚关掉的会话还有动作在路上是正常的，不记；拿别人的编号才记。 */
    private Live mine(UUID who, int id) {
        Live l = all.get(id);
        if (l != null && !l.who.equals(who)) {
            warn("{} used UI session {} of another player", who, id);
            return null;
        }
        return l;
    }

    private boolean spend(UUID who) {
        long now = nanos.getAsLong();
        Budget b = budgets.computeIfAbsent(who, k -> new Budget());
        if (b.at != 0) b.left = Math.min(BURST, b.left + (now - b.at) * 1e-9 * RATE);
        b.at = now;
        if (b.left < 1) return false;
        b.left--;
        return true;
    }

    private boolean valid(Live l) {
        boolean ok;
        try {
            ok = l.session.internalValid(l.player);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("UI session {} failed in stillValid", l.session.viewId(), e);
            l.close(Reason.ERROR);
            return false;
        }
        if (!ok) l.close(Reason.TOO_FAR);
        return ok;
    }

    /** 刻末：发变了的，隔一阵查还该不该开着。 */
    public void tick() {
        if (all.isEmpty()) return;
        if (++ticks % 10 == 0) for (Live l : List.copyOf(all.values())) if (!l.closed) valid(l);
        if (dirty.isEmpty()) return;
        for (Live l : List.copyOf(dirty)) l.flush();
        dirty.clear();
    }

    private void close(Live l, Reason reason, boolean tell) {
        if (l.closed) return;
        l.closed = true;
        all.remove(l.id);
        dirty.remove(l);
        List<Live> mine = byPlayer.get(l.who);
        if (mine != null && mine.remove(l) && mine.isEmpty()) byPlayer.remove(l.who);
        l.session.internalAttach(null);
        if (tell) l.out.accept(new SessionPackets.Close(l.id, reason));
        try {
            l.session.internalClosed(l.player, reason);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("UI session {} failed in onClose", l.session.viewId(), e);
        }
    }

    /** 死亡、换维度。 */
    public void closeAll(UUID who, Reason reason) {
        for (Live l : List.copyOf(byPlayer.getOrDefault(who, List.of()))) l.close(reason);
    }

    /** 断线：不用告诉客户端了。 */
    public void left(UUID who) {
        for (Live l : List.copyOf(byPlayer.getOrDefault(who, List.of()))) close(l, Reason.GONE, false);
        budgets.remove(who);
    }

    public void purge(Predicate<Class<?>> stale) {
        for (Live l : List.copyOf(all.values())) if (stale.test(l.session.getClass())) l.close(Reason.SCRIPT_RELOAD);
    }

    public int count() { return all.size(); }

    /** 伪造的包能刷很多，五秒最多记一条。 */
    private void warn(String text, Object... args) {
        long now = nanos.getAsLong();
        if (warned != Long.MIN_VALUE && now - warned < 5_000_000_000L) return;
        warned = now;
        LOGGER.warn(text, args);
    }
}
