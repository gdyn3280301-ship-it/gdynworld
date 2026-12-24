package com.gaodynasty.gdynworld.internal.client.uikit.text;

/**
 * 轻量算术表达式求值器（纯 Java，供数字框支持输入如 {@code 16*4}、{@code (10+5)/2}、{@code -3.5+10}）。
 * 支持加减乘除、括号与一元正负号，无反射、无脚本引擎开销。
 */
public final class ExprEval {
    private final String s;
    private int pos;

    private ExprEval(String s) {
        this.s = s;
    }

    /** 求值成功返回结果，空串或非法表达式返回 {@link Double#NaN}。 */
    public static double eval(String expr) {
        if (expr == null) return Double.NaN;
        String trimmed = expr.trim();
        if (trimmed.isEmpty()) return Double.NaN;
        ExprEval p = new ExprEval(trimmed);
        double v = p.parseExpr();
        p.skipWs();
        if (p.pos != p.s.length() || Double.isNaN(v) || Double.isInfinite(v)) {
            return Double.NaN;
        }
        return v;
    }

    private void skipWs() {
        while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
    }

    private double parseExpr() {
        double left = parseTerm();
        while (true) {
            skipWs();
            if (pos >= s.length()) break;
            char op = s.charAt(pos);
            if (op == '+' || op == '-') {
                pos++;
                double right = parseTerm();
                if (Double.isNaN(right)) return Double.NaN;
                left = op == '+' ? left + right : left - right;
            } else {
                break;
            }
        }
        return left;
    }

    private double parseTerm() {
        double left = parseUnary();
        while (true) {
            skipWs();
            if (pos >= s.length()) break;
            char op = s.charAt(pos);
            if (op == '*' || op == '/') {
                pos++;
                double right = parseUnary();
                if (Double.isNaN(right)) return Double.NaN;
                if (op == '/') {
                    if (right == 0.0) return Double.NaN;
                    left /= right;
                } else {
                    left *= right;
                }
            } else {
                break;
            }
        }
        return left;
    }

    private double parseUnary() {
        skipWs();
        if (pos < s.length()) {
            char c = s.charAt(pos);
            if (c == '+') { pos++; return parseUnary(); }
            if (c == '-') { pos++; return -parseUnary(); }
        }
        return parsePrimary();
    }

    private double parsePrimary() {
        skipWs();
        if (pos >= s.length()) return Double.NaN;
        if (s.charAt(pos) == '(') {
            pos++;
            double v = parseExpr();
            skipWs();
            if (pos >= s.length() || s.charAt(pos) != ')') return Double.NaN;
            pos++;
            return v;
        }
        int start = pos;
        boolean hasDot = false;
        while (pos < s.length()) {
            char c = s.charAt(pos);
            if (c >= '0' && c <= '9') {
                pos++;
            } else if (c == '.' && !hasDot) {
                hasDot = true;
                pos++;
            } else {
                break;
            }
        }
        if (pos == start || (pos == start + 1 && hasDot)) return Double.NaN;
        try {
            return Double.parseDouble(s.substring(start, pos));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
