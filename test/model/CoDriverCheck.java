package com.gaodynasty.gdynworld.internal.co;

import com.gaodynasty.gdynworld.api.script.*;
import java.util.ArrayList;
import java.util.List;

/** 独立 JVM 执行。手写挂起点，只验证驱动与信号，不覆盖脚本编译器。 */
public final class CoDriverCheck extends CoDriver {
    private CoDriverCheck(CoBody body) {
        super(new CoFrame(body, "check", 0, 2, 0));
    }

    @Override boolean schedule() { return false; }
    @Override void onWake() { advance(); }

    private static void check(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
        System.out.println("PASS " + name);
    }

    public static void main(String[] args) {
        Signal<Integer> signal = new Signal<>("test");
        int[] state = {0, 0};
        CoBody body = frame -> {
            if (frame.state == 0) {
                frame.arm(1);
                Co.await(signal);
                frame.suspendAt(1);
                return;
            }
            try {
                state[0] = (Integer) frame.resume();
            } finally {
                state[1]++;
            }
        };
        CoDriverCheck task = new CoDriverCheck(body);
        task.advance();
        signal.emit(7);
        signal.emit(9);
        check(task.finished && state[0] == 7 && state[1] == 1 && !signal.listened(), "signal once");
        task = new CoDriverCheck(body);
        task.advance();
        task.cancelFrame();
        task.cancelFrame();
        signal.emit(10);
        check(task.finished && state[0] == 7 && state[1] == 2 && !signal.listened(), "cancel once");

        Cell<Integer> cell = new Cell<>("value", 0);
        List<Integer> out = new ArrayList<>();
        cell.changes().on(out::add);
        cell.set(1);
        cell.set(2);
        Signals.flush(Signals.CLIENT_END);
        check(out.equals(List.of(2)), "coalesce");
        out.clear();
        signal.filter(x -> x > 0).map(x -> x * 2).coalesce().once(out::add);
        signal.emit(3);
        signal.emit(-4);
        Signals.flush(Signals.CLIENT_END);
        check(out.equals(List.of(6)) && !signal.listened(), "derived coalesce and detach");

        boolean[] caught = {false};
        task = new CoDriverCheck(frame -> {
            if (frame.state == 0) {
                frame.arm(1);
                Co.waitUntil(() -> { throw new IllegalArgumentException(); });
                frame.suspendAt(1);
                return;
            }
            try {
                frame.resume();
            } catch (IllegalArgumentException expected) {
                caught[0] = true;
            }
        });
        task.advance();
        check(caught[0] && task.finished && !task.failed, "predicate exception at resume");
        int[] tries = {0};
        Cell<Integer> computed = Cell.computed("retry", () -> {
            if (++tries[0] == 1) throw new IllegalArgumentException();
            return 12;
        }, cell);
        try {
            computed.get();
            throw new AssertionError("expected computation failure");
        } catch (IllegalArgumentException expected) {
            check(Integer.valueOf(12).equals(computed.get()), "computed retry");
        }
    }
}
