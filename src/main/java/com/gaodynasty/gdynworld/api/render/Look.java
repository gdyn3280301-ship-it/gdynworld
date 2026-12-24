package com.gaodynasty.gdynworld.api.render;

import org.jetbrains.annotations.Nullable;

/** 一段内联文字的样子。每个方法返回改过的一份，原来的不变，所以里层的标记在外层的基础上改。 */
public final class Look implements Cloneable {
    public static final Look PLAIN = new Look();

    /** 垫在字后面的底，{@code pad} 是左右留的空。颜色是 0 就不画。 */
    public record Box(int fill, int hover, int border, float radius, float pad) {}

    /** 逐字改颜色和位置：渐变、波浪、打字机都用它。每帧每个字调一次。 */
    @FunctionalInterface
    public interface Paint { void at(Glyph glyph); }

    /** 一个字。{@code index} / {@code count} 是它在这对标记里第几个、一共几个；{@code dx}、{@code dy}、{@code color} 随便改。 */
    public static final class Glyph {
        public int index, count, color;
        public float seconds, dx, dy;
    }

    private @Nullable Integer color;
    private float scale = 1f;
    private boolean bold, italic, underline, strike;
    private @Nullable Box box;
    private @Nullable Paint paint;
    private @Nullable Runnable click;
    private InlineText.@Nullable Tag action;
    private @Nullable String tip;

    private Look() {}

    private Look copy() {
        try { return (Look) clone(); }
        catch (CloneNotSupportedException e) { throw new AssertionError(e); }
    }

    /** 没改就是 null，用外面给的颜色。 */
    public @Nullable Integer color() { return color; }
    public float scale() { return scale; }
    public boolean bold() { return bold; }
    public boolean italic() { return italic; }
    public boolean underline() { return underline; }
    public boolean strike() { return strike; }
    public @Nullable Box box() { return box; }
    public @Nullable Paint paint() { return paint; }
    public @Nullable Runnable click() { return click; }
    public InlineText.@Nullable Tag action() { return action; }
    public @Nullable String tip() { return tip; }

    public Look color(int argb) { var l = copy(); l.color = argb; return l; }
    /** 相对外层放大多少倍。 */
    public Look scale(float times) { var l = copy(); l.scale = Math.clamp(scale * times, 0.5f, 4f); return l; }
    public Look bold(boolean on) { var l = copy(); l.bold = on; return l; }
    public Look italic(boolean on) { var l = copy(); l.italic = on; return l; }
    public Look underline(boolean on) { var l = copy(); l.underline = on; return l; }
    public Look strike(boolean on) { var l = copy(); l.strike = on; return l; }
    public Look box(@Nullable Box box) { var l = copy(); l.box = box; return l; }
    public Look paint(@Nullable Paint paint) { var l = copy(); l.paint = paint; return l; }
    /** 点了做什么。 */
    public Look click(@Nullable Runnable run) { var l = copy(); l.click = run; return l; }
    /** 点了交给显示它的界面，界面不管再找 {@link InlineText.Scope#action} 登记的，名字是标记的值。 */
    public Look action(InlineText.@Nullable Tag tag) { var l = copy(); l.action = tag; return l; }
    /** 鼠标停上去的提示，里面也可以写标记。 */
    public Look tip(@Nullable String markup) { var l = copy(); l.tip = markup; return l; }

    boolean hot() { return click != null || action != null; }

    /** 和外层比，是不是自成一块（一起变亮、一起点）。 */
    boolean sameBlock(Look outer) { return box == outer.box && click == outer.click && action == outer.action && tip == outer.tip; }
}
