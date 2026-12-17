package com.gaodynasty.gdynworld.internal.pack;

import org.jetbrains.annotations.Nullable;

/**
 * 版本号 {@code 主.次.补丁}（可以带 {@code -预发布}，预发布比同号正式版低）和范围：
 * {@code *}、{@code 1.2.3}、{@code 1.2}（= 1.2.x）、{@code 1.x}、{@code =1.2.3}、{@code ^1.2.3}、{@code ~1.2.3}、{@code >=1.2}、{@code >1}、{@code <2}、{@code <=2.1}，
 * 空格隔开是「且」，{@code ||} 是「或」。少写的部分按 0。
 */
public final class Semver {
    private Semver() {}

    /** [主, 次, 补丁, 是否正式版(1/0)]；不合法返回 null。 */
    @Nullable
    static int[] parse(String v) {
        v = v.trim();
        if (v.startsWith("v")) v = v.substring(1);
        int pre = 1;
        int dash = v.indexOf('-');
        if (dash >= 0) {
            pre = 0;
            v = v.substring(0, dash);
        }
        int plus = v.indexOf('+');
        if (plus >= 0) v = v.substring(0, plus);
        String[] parts = v.split("\\.");
        if (parts.length == 0 || parts.length > 3) return null;
        int[] out = {0, 0, 0, pre};
        try {
            for (int i = 0; i < parts.length; i++) {
                out[i] = Integer.parseInt(parts[i]);
                if (out[i] < 0) return null;
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }

    static int compare(int[] a, int[] b) {
        for (int i = 0; i < 4; i++) {
            if (a[i] != b[i]) return Integer.compare(a[i], b[i]);
        }
        return 0;
    }

    public static boolean validRange(String range) {
        try {
            matches("0.0.0", range);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static boolean matches(String version, String range) {
        int[] v = parse(version);
        if (v == null) return false;
        for (String alt : range.split("\\|\\|")) {
            boolean all = true;
            for (String term : alt.trim().split("\\s+")) {
                if (term.isEmpty()) continue;
                if (!term(v, term)) {
                    all = false;
                    break;
                }
            }
            if (all) return true;
        }
        return false;
    }

    private static boolean term(int[] v, String t) {
        if (t.equals("*") || t.equalsIgnoreCase("x")) return true;
        String op = t.startsWith(">=") || t.startsWith("<=") ? t.substring(0, 2)
                : t.startsWith(">") || t.startsWith("<") || t.startsWith("=") || t.startsWith("^") || t.startsWith("~") ? t.substring(0, 1) : "";
        String body = t.substring(op.length());
        if (op.isEmpty() || op.equals("=")) {
            // 1.2、1.x、1.2.*：前几段对上就行
            String[] parts = body.split("\\.");
            boolean partial = parts.length < 3;
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].equals("x") || parts[i].equals("X") || parts[i].equals("*")) {
                    partial = true;
                    parts = java.util.Arrays.copyOf(parts, i);
                    break;
                }
            }
            if (partial) {
                int[] b = parse(parts.length == 0 ? "0" : String.join(".", parts));
                if (b == null) throw new IllegalArgumentException("bad version range: " + t);
                for (int i = 0; i < parts.length; i++) if (v[i] != b[i]) return false;
                return v[3] == 1;
            }
        }
        int[] b = parse(body);
        if (b == null) throw new IllegalArgumentException("bad version range: " + t);
        int c = compare(v, b);
        return switch (op) {
            case ">=" -> c >= 0;
            case "<=" -> c <= 0;
            case ">" -> c > 0;
            case "<" -> c < 0;
            case "^" -> c >= 0 && (b[0] != 0 ? v[0] == b[0] : b[1] != 0 ? v[0] == 0 && v[1] == b[1] : v[0] == 0 && v[1] == 0 && v[2] == b[2]);
            case "~" -> c >= 0 && v[0] == b[0] && v[1] == b[1];
            default -> c == 0;
        };
    }
}
