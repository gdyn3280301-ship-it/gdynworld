package com.gaodynasty.gdynworld.internal.client.uikit.tree;

import com.gaodynasty.gdynworld.api.ui.UiState;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * 响应式依赖追踪器：
 * <ul>
 *   <li>每次执行某个节点的 {@code build} 段落前压栈；期间所有 {@link UiState#get()} 记为该段依赖；</li>
 *   <li>{@link UiState#set} 触发时，只把订阅它的节点标脏（{@link UiNode#DIRTY_REBUILD}），一帧内多次修改自动合并；</li>
 *   <li>若在 {@code build()} 执行期间调用 {@link UiState#set}，直接抛出带调用位置的异常。</li>
 * </ul>
 */
public final class StateTracker {
    private static final ThreadLocal<Deque<UiNode>> STACK = ThreadLocal.withInitial(ArrayDeque::new);
    private static final IdentityHashMap<UiState<?>, Set<UiNode>> SUBSCRIBERS = new IdentityHashMap<>();

    private StateTracker() {}

    public static void pushScope(UiNode node) {
        clearSubscriptions(node);
        STACK.get().push(node);
    }

    public static void popScope() {
        Deque<UiNode> stack = STACK.get();
        if (!stack.isEmpty()) {
            stack.pop();
        }
    }

    public static boolean isBuilding() {
        return !STACK.get().isEmpty();
    }

    public static void recordRead(UiState<?> state) {
        Deque<UiNode> stack = STACK.get();
        if (stack.isEmpty()) return;
        UiNode scope = stack.peek();
        scope.subscribedStates.add(state);
        synchronized (SUBSCRIBERS) {
            SUBSCRIBERS.computeIfAbsent(state, k -> Collections.newSetFromMap(new IdentityHashMap<>())).add(scope);
        }
    }

    public static void checkWritable(UiState<?> state) {
        if (isBuilding()) {
            StackTraceElement caller = findCaller();
            String loc = caller == null ? "unknown" : caller.getClassName() + "." + caller.getMethodName()
                    + "(" + caller.getFileName() + ":" + caller.getLineNumber() + ")";
            throw new IllegalStateException("Cannot mutate UiState (" + state + ") during build() at " + loc);
        }
    }

    public static void notifyChanged(UiState<?> state) {
        Set<UiNode> nodes;
        synchronized (SUBSCRIBERS) {
            Set<UiNode> s = SUBSCRIBERS.get(state);
            if (s == null || s.isEmpty()) return;
            nodes = Collections.newSetFromMap(new IdentityHashMap<>());
            nodes.addAll(s);
        }
        for (UiNode n : nodes) {
            if (!n.disposed) {
                n.markDirty(UiNode.DIRTY_REBUILD);
            }
        }
    }

    public static void clearSubscriptions(UiNode node) {
        if (node.subscribedStates.isEmpty()) return;
        synchronized (SUBSCRIBERS) {
            for (UiState<?> s : node.subscribedStates) {
                Set<UiNode> set = SUBSCRIBERS.get(s);
                if (set != null) {
                    set.remove(node);
                    if (set.isEmpty()) SUBSCRIBERS.remove(s);
                }
            }
        }
        node.subscribedStates.clear();
    }

    public static int subscriberCount(UiState<?> state) {
        synchronized (SUBSCRIBERS) {
            Set<UiNode> set = SUBSCRIBERS.get(state);
            return set == null ? 0 : set.size();
        }
    }

    private static StackTraceElement findCaller() {
        for (StackTraceElement e : Thread.currentThread().getStackTrace()) {
            String cn = e.getClassName();
            if (!cn.equals(Thread.class.getName())
                    && !cn.equals(StateTracker.class.getName())
                    && !cn.equals(UiState.class.getName())) {
                return e;
            }
        }
        return null;
    }
}
