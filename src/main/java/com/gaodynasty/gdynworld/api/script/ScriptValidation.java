package com.gaodynasty.gdynworld.api.script;

import java.util.List;
import java.util.Map;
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
    public static Result validate(Side side, Map<String,String> sources) {
        return ScriptCompiler.validate(java.util.Objects.requireNonNull(side), Map.copyOf(sources));
    }
}
