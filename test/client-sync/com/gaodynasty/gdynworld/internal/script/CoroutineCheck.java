package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.Signal;
import com.gaodynasty.gdynworld.internal.exec.Behavior;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 协程改写：用真实脚本源码走一遍 ECJ 编译 + 字节码改写 + 装类，再按行为树节点一刻一刻推进。
 * 覆盖顺序、循环里挂起、跨挂起点的各种局部变量（含 long / double 和 this）、try/catch/finally、取消、子行为失败、
 * 事件和超时、重新开始，以及编译期报错（表达式中间挂起、普通方法里挂起、persist 的限制）。
 */
public final class CoroutineCheck {
    private static final String SAMPLE = """
            package co.test;

            import static com.gaodynasty.gdynworld.api.script.Co.*;
            import com.gaodynasty.gdynworld.api.script.*;
            import com.gaodynasty.gdynworld.internal.exec.Behavior;
            import java.util.*;

            public class Sample {
                public static List<String> log = new ArrayList<>();
                public static boolean flag;
                final String name;

                public Sample(String name) { this.name = name; }

                @Coroutine
                public static Behavior<Object> seq(int n, String tag) {
                    long big = 1L << 40;
                    double d = 1.5;
                    float f = 2.5f;
                    char c = 'x';
                    for (int i = 0; i < n; i++) {
                        log.add(tag + i);
                        nextTick();
                    }
                    sleep(3);
                    log.add("slept " + big + " " + d + " " + f + " " + c);
                    try {
                        waitUntil(() -> flag);
                        log.add("flag");
                    } finally {
                        log.add("fin");
                    }
                    return null;
                }

                @Coroutine
                public Behavior<Object> inst(Behavior<Object> child) {
                    String before = name + "!";
                    try {
                        await(child);
                        log.add("never");
                    } catch (CoFailed e) {
                        log.add("caught " + e.reason() + " " + before);
                    }
                    log.add(this.name);
                    return null;
                }

                @Coroutine
                public static Behavior<Object> cancelMe() {
                    try {
                        sleep(100);
                        log.add("never");
                    } finally {
                        log.add("cancel-fin");
                    }
                    return null;
                }

                @Coroutine
                public static Behavior<Object> sig(Signal<Integer> s) {
                    Integer v = await(s);
                    log.add("got " + v);
                    Integer w = await(s, 2);
                    log.add("timeout " + w);
                    String h = helper(await(s));     // 静态方法的实参里挂起可以
                    log.add("static " + h);
                    return null;
                }

                static String helper(Integer v) { return "h" + v; }

                @Coroutine
                public static Behavior<Object> nested() {
                    log.add("outer");
                    await(seq(1, "in"));
                    log.add("outer done");
                    return null;
                }
            }
            """;

    private static final String BAD = """
            package co.test;

            import static com.gaodynasty.gdynworld.api.script.Co.*;
            import com.gaodynasty.gdynworld.api.script.*;
            import com.gaodynasty.gdynworld.internal.exec.Behavior;
            import java.util.*;

            public class Bad {
                static List<String> log = new ArrayList<>();
                @Coroutine
                public Behavior<Object> mid(Signal<Integer> s) {
                    log.add(new StringBuilder(String.valueOf(await(s))).toString());
                    return null;
                }
                public void plain() { sleep(2); }
                @Coroutine(persist = true)
                public static void keep() {
                    Object o = new Object();
                    sleep(2);
                    log.add(o.toString());
                }
            }
            """;

    private static int passed;

    public static void main(String[] args) throws Exception {
        Map<String, Class<?>> classes = load("co.test.Sample", SAMPLE);
        Class<?> sample = classes.get("co.test.Sample");
        @SuppressWarnings("unchecked") List<String> log = (List<String>) sample.getField("log").get(null);
        Field flag = sample.getField("flag");

        // 顺序、循环、各种局部变量、sleep、waitUntil、finally
        Behavior<Object> b = behavior(sample.getMethod("seq", int.class, String.class).invoke(null, 2, "a"));
        b.start(null);
        int ticks = run(b, 20, () -> {
            try {
                if (log.contains("slept " + (1L << 40) + " 1.5 2.5 x")) flag.setBoolean(null, true);
            } catch (IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        });
        check(log.equals(List.of("a0", "a1", "slept " + (1L << 40) + " 1.5 2.5 x", "flag", "fin")), "sequence " + log);
        check(ticks >= 6, "suspended across ticks (" + ticks + ")");

        // 同一个节点重新开始：用最初的参数从头来
        log.clear();
        flag.setBoolean(null, true);
        b.start(null);
        run(b, 20, null);
        check(log.equals(List.of("a0", "a1", "slept " + (1L << 40) + " 1.5 2.5 x", "flag", "fin")), "restart " + log);

        // 实例方法、子行为失败抛 CoFailed、catch 之后接着走
        log.clear();
        Object inst = sample.getConstructor(String.class).newInstance("bob");
        Behavior<Object> failing = new Behavior<>() {
            int n;
            @Override public Status tick(Object a) { return ++n < 2 ? Status.RUNNING : Status.FAILURE; }
            @Override public String failReason() { return "fail.test"; }
        };
        b = behavior(sample.getMethod("inst", Behavior.class).invoke(inst, failing));
        b.start(null);
        Behavior.Status s = runStatus(b, 10);
        check(s == Behavior.Status.SUCCESS && log.equals(List.of("caught fail.test bob!", "bob")), "child failure " + log);

        // 取消：finally 执行一次
        log.clear();
        b = behavior(sample.getMethod("cancelMe").invoke(null));
        b.start(null);
        b.tick(null);
        b.tick(null);
        b.stop(null);
        b.stop(null);
        check(log.equals(List.of("cancel-fin")), "cancel runs finally once " + log);

        // 事件、超时、静态方法实参里挂起
        log.clear();
        Signal<Integer> sig = new Signal<>("test");
        b = behavior(sample.getMethod("sig", Signal.class).invoke(null, sig));
        b.start(null);
        b.tick(null);
        sig.emit(7);
        b.tick(null);
        for (int i = 0; i < 4; i++) b.tick(null);
        sig.emit(9);
        s = runStatus(b, 3);
        check(s == Behavior.Status.SUCCESS && log.equals(List.of("got 7", "timeout null", "static h9")), "signal " + log);
        check(!sig.listened(), "no subscription left");

        // 嵌套协程
        log.clear();
        b = behavior(sample.getMethod("nested").invoke(null));
        b.start(null);
        runStatus(b, 20);
        check(log.equals(List.of("outer", "in0", "slept " + (1L << 40) + " 1.5 2.5 x", "flag", "fin", "outer done")), "nested " + log);

        // 编译期报错
        List<String> errors = errors("co.test.Bad", BAD);
        check(errors.stream().anyMatch(e -> e.contains("cannot suspend while constructing an object")), "constructor suspend error " + errors);
        check(errors.stream().anyMatch(e -> e.contains("directly inside a @Coroutine")), "plain method error " + errors);
        check(errors.stream().anyMatch(e -> e.contains("persist = true only allows")), "persist type error " + errors);

        System.out.println("CoroutineCheck: " + passed + " checks passed");
    }

    @SuppressWarnings("unchecked")
    private static Behavior<Object> behavior(Object o) {
        return (Behavior<Object>) o;
    }

    private static int run(Behavior<Object> b, int max, Runnable each) {
        for (int i = 1; i <= max; i++) {
            if (each != null) each.run();
            if (b.tick(null) != Behavior.Status.RUNNING) return i;
        }
        throw new AssertionError("did not finish in " + max + " ticks");
    }

    private static Behavior.Status runStatus(Behavior<Object> b, int max) {
        for (int i = 0; i < max; i++) {
            Behavior.Status s = b.tick(null);
            if (s != Behavior.Status.RUNNING) return s;
        }
        throw new AssertionError("did not finish in " + max + " ticks");
    }

    private static ScriptCompiler.Result compile(String name, String text) {
        String file = name.replace('.', '/') + ".java";
        return ScriptCompiler.compile(List.of(new ScriptCompiler.Unit(name, file, text)), Map.of(), CoroutineCheck.class.getClassLoader());
    }

    private static List<String> errors(String name, String text) {
        return compile(name, text).errors().getOrDefault(name, List.of());
    }

    private static Map<String, Class<?>> load(String name, String text) throws Exception {
        ScriptCompiler.Result r = compile(name, text);
        if (!r.errors().isEmpty()) throw new AssertionError("compile errors " + r.errors());
        Map<String, byte[]> bytes = new HashMap<>(r.classes().get(name));
        ClassLoader l = new ClassLoader(CoroutineCheck.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String n) throws ClassNotFoundException {
                byte[] b = bytes.get(n);
                if (b == null) throw new ClassNotFoundException(n);
                return defineClass(n, b, 0, b.length);
            }
        };
        Map<String, Class<?>> out = new HashMap<>();
        for (String n : new ArrayList<>(bytes.keySet())) out.put(n, l.loadClass(n));
        return out;
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        passed++;
        System.out.println("PASS " + what);
    }
}
