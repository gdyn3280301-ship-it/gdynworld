package com.gaodynasty.gdynworld.internal.client.uikit.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 轻量 Java / GLSL 语法高亮分词器（纯 Java，可离线单测）。
 */
public final class CodeHighlighter {
    public enum TokenKind { PLAIN, KEYWORD, TYPE, NUMBER, STRING, COMMENT, ANNOTATION }

    public record Span(int start, int end, TokenKind kind) {}

    public record Diagnostic(int line, String message) {}

    private static final Set<String> JAVA_KEYWORDS = Set.of(
            "public", "private", "protected", "class", "interface", "record", "enum", "extends", "implements",
            "static", "final", "void", "return", "if", "else", "for", "while", "switch", "case", "default",
            "new", "this", "super", "try", "catch", "finally", "throw", "throws", "import", "package",
            "true", "false", "null", "var", "break", "continue"
    );

    private static final Set<String> JAVA_TYPES = Set.of(
            "int", "long", "float", "double", "boolean", "byte", "short", "char",
            "String", "List", "Map", "Set", "Vec3", "UiState", "Build", "View"
    );

    private static final Set<String> GLSL_KEYWORDS = Set.of(
            "uniform", "in", "out", "inout", "layout", "const", "void", "return", "if", "else",
            "for", "while", "break", "continue", "discard", "struct", "precision", "highp", "mediump", "lowp"
    );

    private static final Set<String> GLSL_TYPES = Set.of(
            "float", "int", "uint", "bool", "vec2", "vec3", "vec4", "ivec2", "ivec3", "ivec4",
            "mat2", "mat3", "mat4", "sampler2D", "samplerCube"
    );

    private CodeHighlighter() {}

    /** 对单行代码分词并返回高亮片段（覆盖整行且按位置升序）。 */
    public static List<Span> tokenizeLine(String line, String language) {
        List<Span> out = new ArrayList<>();
        if (line == null || line.isEmpty()) return out;
        boolean isGlsl = "glsl".equalsIgnoreCase(language);
        Set<String> keywords = isGlsl ? GLSL_KEYWORDS : JAVA_KEYWORDS;
        Set<String> types = isGlsl ? GLSL_TYPES : JAVA_TYPES;

        int n = line.length();
        int i = 0;
        while (i < n) {
            char c = line.charAt(i);
            // Line comment
            if (c == '/' && i + 1 < n && line.charAt(i + 1) == '/') {
                out.add(new Span(i, n, TokenKind.COMMENT));
                break;
            }
            // Preprocessor (#version, #define) in GLSL or @Annotation in Java
            if ((isGlsl && c == '#') || (!isGlsl && c == '@')) {
                int s = i++;
                while (i < n && (Character.isLetterOrDigit(line.charAt(i)) || line.charAt(i) == '_')) i++;
                out.add(new Span(s, i, TokenKind.ANNOTATION));
                continue;
            }
            // String literal
            if (c == '"' || c == '\'') {
                int s = i++;
                while (i < n) {
                    if (line.charAt(i) == '\\' && i + 1 < n) { i += 2; continue; }
                    if (line.charAt(i) == c) { i++; break; }
                    i++;
                }
                out.add(new Span(s, i, TokenKind.STRING));
                continue;
            }
            // Number
            if (Character.isDigit(c)) {
                int s = i++;
                while (i < n && (Character.isLetterOrDigit(line.charAt(i)) || line.charAt(i) == '.')) i++;
                out.add(new Span(s, i, TokenKind.NUMBER));
                continue;
            }
            // Identifier / keyword / type
            if (Character.isLetter(c) || c == '_') {
                int s = i++;
                while (i < n && (Character.isLetterOrDigit(line.charAt(i)) || line.charAt(i) == '_')) i++;
                String word = line.substring(s, i);
                TokenKind kind = keywords.contains(word) ? TokenKind.KEYWORD
                        : (types.contains(word) ? TokenKind.TYPE : TokenKind.PLAIN);
                out.add(new Span(s, i, kind));
                continue;
            }
            // Plain punctuation / whitespace
            int s = i++;
            while (i < n) {
                char nc = line.charAt(i);
                if (Character.isLetterOrDigit(nc) || nc == '_' || nc == '"' || nc == '\'' || nc == '@' || nc == '#'
                        || (nc == '/' && i + 1 < n && line.charAt(i + 1) == '/')) break;
                i++;
            }
            out.add(new Span(s, i, TokenKind.PLAIN));
        }
        return out;
    }

    public static int colorFor(TokenKind kind) {
        return switch (kind) {
            case KEYWORD -> 0xFF7AA2F7;
            case TYPE -> 0xFF5FBF8A;
            case NUMBER -> 0xFFE0B050;
            case STRING -> 0xFFC3E88D;
            case COMMENT -> 0xFF6B7080;
            case ANNOTATION -> 0xFFC792EA;
            default -> 0xFFECEDEF;
        };
    }
}
