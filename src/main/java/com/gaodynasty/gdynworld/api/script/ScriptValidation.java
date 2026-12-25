package com.gaodynasty.gdynworld.api.script;

import java.util.List;
import java.util.Map;
import com.gaodynasty.gdynworld.internal.script.ScriptCheck;
import com.gaodynasty.gdynworld.internal.script.ScriptCompiler;

/** In-memory ECJ check. No script class definition, initialization or runtime mutation. */
public final class ScriptValidation {
    private ScriptValidation() {}
    public enum Side { SERVER, CLIENT }
    public record Diagnostic(String path, int line, int column, String message) {}
    public record Result(List<Diagnostic> diagnostics) {
        public Result { diagnostics = List.copyOf(diagnostics); }
        public boolean success() { return diagnostics.isEmpty(); }
    }
    /**
     * 检查的结果。
     *
     * @param diagnostics 要查的文件自己的错，写进去加载会失败
     * @param affected    用到它们的脚本因此出的错
     * @param warnings    可能有问题，不影响 {@link #ok}
     */
    public record Report(long ms, List<Diagnostic> diagnostics, List<Diagnostic> affected, List<Diagnostic> warnings) {
        public boolean ok() { return diagnostics.isEmpty() && affected.isEmpty(); }

        /** {@code {ok, ms, diagnostics, affected, warnings}}，后三个都是 {@code [{path, line, column, message}]}，说不准的行列不写。 */
        public com.google.gson.JsonObject json() { return ScriptCheck.json(this); }
    }

    /**
     * 对着本机现在装的脚本包检查改了的脚本：编译、钩子和改写的位置、包依赖、注解写法。不加载、不写文件，正在跑的脚本不受影响，哪个线程都能调。
     *
     * @param sources {@code 包/server_scripts|client_scripts|tests/路径.java} → 内容，内容是 null 就读磁盘上的
     */
    public static Report check(Map<String, String> sources) {
        return ScriptCheck.check(sources);
    }

    /** 不看装了什么，只把这一整套源码编一遍。 */
    public static Result validate(Side side, Map<String,String> sources) {
        return ScriptCompiler.validate(java.util.Objects.requireNonNull(side), Map.copyOf(sources));
    }
}
