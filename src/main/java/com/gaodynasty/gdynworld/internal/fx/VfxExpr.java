package com.gaodynasty.gdynworld.internal.fx;

import java.util.function.ToDoubleFunction;

/**
 * 组合特效定义里的数值表达式：数字、变量（{@code radius}、{@code h}……）、{@code + - * /}、括号、{@code min(a,b)} {@code max(a,b)}。
 * 加载时编译成函数，放特效时只是求值。
 */
public final class VfxExpr {
    /** 按名字取变量（没有的是 0）。 */
    public interface Vars {
        double get(String name);
    }

    public static final ToDoubleFunction<Vars> ZERO = v -> 0;

    private final String src;
    private int at;

    private VfxExpr(String src) {
        this.src = src;
    }

    public static ToDoubleFunction<Vars> constant(double d) {
        return v -> d;
    }

    public static ToDoubleFunction<Vars> compile(String src) {
        VfxExpr p = new VfxExpr(src);
        ToDoubleFunction<Vars> f = p.expr();
        p.skip();
        if (p.at != src.length()) {
            throw new IllegalArgumentException("unexpected '" + src.substring(p.at) + "' in " + src);
        }
        return f;
    }

    private void skip() {
        while (at < src.length() && Character.isWhitespace(src.charAt(at))) {
            at++;
        }
    }

    private boolean eat(char c) {
        skip();
        if (at < src.length() && src.charAt(at) == c) {
            at++;
            return true;
        }
        return false;
    }

    private ToDoubleFunction<Vars> expr() {
        ToDoubleFunction<Vars> l = term();
        while (true) {
            if (eat('+')) {
                var a = l; var b = term(); l = v -> a.applyAsDouble(v) + b.applyAsDouble(v);
            } else if (eat('-')) {
                var a = l; var b = term(); l = v -> a.applyAsDouble(v) - b.applyAsDouble(v);
            } else {
                return l;
            }
        }
    }

    private ToDoubleFunction<Vars> term() {
        ToDoubleFunction<Vars> l = factor();
        while (true) {
            if (eat('*')) {
                var a = l; var b = factor(); l = v -> a.applyAsDouble(v) * b.applyAsDouble(v);
            } else if (eat('/')) {
                var a = l; var b = factor(); l = v -> { double d = b.applyAsDouble(v); return d == 0 ? 0 : a.applyAsDouble(v) / d; };
            } else {
                return l;
            }
        }
    }

    private ToDoubleFunction<Vars> factor() {
        skip();
        if (eat('-')) {
            var f = factor();
            return v -> -f.applyAsDouble(v);
        }
        if (eat('(')) {
            var f = expr();
            if (!eat(')')) {
                throw new IllegalArgumentException("missing ) in " + src);
            }
            return f;
        }
        int start = at;
        if (at < src.length() && (Character.isDigit(src.charAt(at)) || src.charAt(at) == '.')) {
            while (at < src.length() && (Character.isDigit(src.charAt(at)) || src.charAt(at) == '.')) {
                at++;
            }
            double d = Double.parseDouble(src.substring(start, at));
            return v -> d;
        }
        while (at < src.length() && (Character.isLetterOrDigit(src.charAt(at)) || src.charAt(at) == '_')) {
            at++;
        }
        if (start == at) {
            throw new IllegalArgumentException("expected a value at " + at + " in " + src);
        }
        String name = src.substring(start, at);
        if ((name.equals("min") || name.equals("max")) && eat('(')) {
            var a = expr();
            if (!eat(',')) {
                throw new IllegalArgumentException("expected , in " + src);
            }
            var b = expr();
            if (!eat(')')) {
                throw new IllegalArgumentException("missing ) in " + src);
            }
            return name.equals("min") ? v -> Math.min(a.applyAsDouble(v), b.applyAsDouble(v))
                    : v -> Math.max(a.applyAsDouble(v), b.applyAsDouble(v));
        }
        return v -> v.get(name);
    }
}
