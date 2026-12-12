package com.gaodynasty.gdynworld.internal.exec;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;

/**
 * 执行上下文：执行器推进一个分支时，节点能拿到当前的分支、它的黑板和所在维度的共享资源池。只在服务端主线程、推进期间有效。
 */
public final class Exec {
    private static final class Frame {
        final Branch<?> branch;
        @Nullable
        final SharedResources shared;
        /** 当前最近的参数表（节点自己的，没有就是分支的）。 */
        Blackboard scope;

        Frame(Branch<?> branch, @Nullable SharedResources shared) {
            this.branch = branch;
            this.shared = shared;
            this.scope = branch.board();
        }
    }

    private static final ArrayDeque<Frame> STACK = new ArrayDeque<>();

    private Exec() {}

    static void push(Branch<?> branch, @Nullable SharedResources shared) {
        STACK.push(new Frame(branch, shared));
    }

    static void pop() {
        STACK.pop();
    }

    /** 正在推进的分支（不在推进期间是 null）。 */
    @Nullable
    public static Branch<?> branch() {
        Frame f = STACK.peek();
        return f != null ? f.branch : null;
    }

    /** 最近的参数表：在某个节点自己的参数表里面就是那张，否则是分支的。 */
    @Nullable
    public static Blackboard board() {
        Frame f = STACK.peek();
        return f != null ? f.scope : null;
    }

    /** 进入一张参数表（返回之前的，出来时交给 {@link #leave}）。不在推进期间返回 null，什么也不做。 */
    @Nullable
    static Blackboard enter(Blackboard table) {
        Frame f = STACK.peek();
        if (f == null) {
            return null;
        }
        Blackboard before = f.scope;
        f.scope = table;
        return before;
    }

    static void leave(@Nullable Blackboard before) {
        Frame f = STACK.peek();
        if (f != null && before != null) {
            f.scope = before;
        }
    }

    /** 所在维度的跨执行者共享资源池。 */
    @Nullable
    public static SharedResources shared() {
        Frame f = STACK.peek();
        return f != null ? f.shared : null;
    }
}
