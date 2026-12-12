package com.gaodynasty.gdynworld.internal.exec;

import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * 参数表（黑板）：按带类型的键读写的一张表。
 * <ul>
 *   <li>每个节点都可以有自己的一张（{@link Behaviors#withParams}）：子树里 {@link Exec#board()} 拿到最近的一张，
 *       读的时候自己没有就往外层找（外层 → 分支的那张），写只写自己这张，不影响外层和兄弟子树；</li>
 *   <li>分支参数表（私有）：{@link Branch#board()}，最外层；</li>
 *   <li>分组黑板（共享）：{@link Group#shared}，同一组的执行实例都能读写；</li>
 *   <li>公开上报：不放在黑板里，用 {@link Reports}（有公开 ID，上层按类型查）。</li>
 * </ul>
 */
public final class Blackboard {
    /** 带类型的键。同一个 id 只用一种类型。 */
    public record Key<T>(String id, Class<T> type) {
        public static <T> Key<T> of(String id, Class<T> type) {
            return new Key<>(id, type);
        }
    }

    private final Map<String, Object> values = new HashMap<>();
    /** 外层的表（读不到往外找）。 */
    @Nullable
    private final Blackboard parent;

    public Blackboard() {
        this(null);
    }

    public Blackboard(@Nullable Blackboard parent) {
        this.parent = parent;
    }

    @Nullable
    public Blackboard parent() {
        return parent;
    }

    @Nullable
    public <T> T get(Key<T> key) {
        Object v = values.get(key.id());
        if (key.type().isInstance(v)) {
            return key.type().cast(v);
        }
        return parent != null ? parent.get(key) : null;
    }

    /** 只看自己这张（不往外层找）。 */
    @Nullable
    public <T> T own(Key<T> key) {
        Object v = values.get(key.id());
        return key.type().isInstance(v) ? key.type().cast(v) : null;
    }

    /** 自己这张的全部键值（只读快照，调试界面用）。 */
    public Map<String, Object> ownValues() {
        return Map.copyOf(values);
    }

    public <T> T getOr(Key<T> key, T fallback) {
        T v = get(key);
        return v != null ? v : fallback;
    }

    public <T> Blackboard put(Key<T> key, @Nullable T value) {
        if (value == null) {
            values.remove(key.id());
        } else {
            values.put(key.id(), value);
        }
        return this;
    }

    public boolean has(Key<?> key) {
        return key.type().isInstance(values.get(key.id())) || parent != null && parent.has(key);
    }

    public void remove(Key<?> key) {
        values.remove(key.id());
    }

    public void clear() {
        values.clear();
    }

    /** 复制自己这张（派单时把参数抄给下层；外层不抄，新表没有外层）。 */
    public Blackboard copy() {
        Blackboard b = new Blackboard();
        b.values.putAll(values);
        return b;
    }
}
