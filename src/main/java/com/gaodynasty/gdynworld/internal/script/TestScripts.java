package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.internal.testing.TestMode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 测试进程里加载到的测试类，和「哪些脚本改过」的记录。 */
public final class TestScripts {
    public record Entry(String id, Class<? extends ScriptTest> type, String text) {}

    private static final List<Entry> ALL = new ArrayList<>();
    /** 上次 {@link #touched} 以后换过的脚本（含依赖它们的）。 */
    private static final Set<String> CHANGED = new HashSet<>();

    private TestScripts() {}

    static void begin(ScriptLibrary library) {
        if (!TestMode.ON) return;
        ALL.clear();
        CHANGED.addAll(library.lastAffected());
    }

    static boolean take(ScriptLibrary.Entry e, Class<?> main) {
        if (!TestMode.ON || !ScriptTest.class.isAssignableFrom(main)) return false;
        if (!java.lang.reflect.Modifier.isAbstract(main.getModifiers())) ALL.add(new Entry(e.id, main.asSubclass(ScriptTest.class), e.text));
        return true;
    }

    public static List<Entry> all() {
        return List.copyOf(ALL);
    }

    /** 自己改了，或者里面用字符串提到的脚本改了（{@code "包:目录/类"}，或者拼接用的 {@code "包:目录/"}）。 */
    public static boolean affected(Entry t) {
        for (String id : CHANGED) {
            if (id.equals(t.id) || t.text.contains(id) || t.text.contains(id.substring(0, id.lastIndexOf('/') + 1) + "\"") && id.contains("/")) return true;
        }
        return false;
    }

    public static void touched() {
        CHANGED.clear();
    }
}
