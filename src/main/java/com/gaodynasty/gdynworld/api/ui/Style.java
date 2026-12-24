package com.gaodynasty.gdynworld.api.ui;

import java.util.Objects;

/**
 * 界面样式属性（链式、纯数据，不含任何渲染或 OpenGL 句柄）。
 * <p>未显式设置的字段保持「未指定」，在层叠合并时不会覆盖低优先级来源（主题、样式表）。
 */
public final class Style {
    public enum Unit { AUTO, PX, PERCENT, FR }
    public enum Display { FLEX, GRID, STACK, NONE }
    public enum Direction { ROW, COLUMN }
    public enum Align { START, CENTER, END, STRETCH }
    public enum Justify { START, CENTER, END, SPACE_BETWEEN, SPACE_AROUND, SPACE_EVENLY }
    public enum Position { RELATIVE, ABSOLUTE }
    public enum Overflow { VISIBLE, HIDDEN, SCROLL }

    public record Length(float value, Unit unit) {
        public static final Length AUTO = new Length(0, Unit.AUTO);
        public static Length px(float v) { return new Length(v, Unit.PX); }
        public static Length percent(float v) { return new Length(v, Unit.PERCENT); }
        public static Length fr(float v) { return new Length(v, Unit.FR); }
        public boolean isAuto() { return unit == Unit.AUTO; }
    }

    public record Edges(float top, float right, float bottom, float left) {
        public static final Edges ZERO = new Edges(0, 0, 0, 0);
        public static Edges all(float v) { return new Edges(v, v, v, v); }
        public static Edges xy(float x, float y) { return new Edges(y, x, y, x); }
        public float horizontal() { return left + right; }
        public float vertical() { return top + bottom; }
    }

    public record Radii(float tl, float tr, float br, float bl) {
        public static final Radii ZERO = new Radii(0, 0, 0, 0);
        public static Radii all(float r) { return new Radii(r, r, r, r); }
    }

    public record Shadow(float offsetX, float offsetY, float blur, int color) {
        public static final Shadow NONE = new Shadow(0, 0, 0, 0);
    }

    // Layout
    public Display display;
    public Direction direction;
    public Boolean wrap;
    public Align alignItems;
    public Align alignSelf;
    public Justify justifyContent;
    public Position position;
    public Overflow overflow;
    public Length width, height, minWidth, maxWidth, minHeight, maxHeight, basis;
    public Length top, right, bottom, left;
    public Float grow, shrink, gap, rowGap, colGap, aspectRatio;
    public Edges padding, margin;
    public Length[] gridColumns;
    public Float gridAutoMin;
    public Integer zIndex;

    // Visual (changing only these never triggers layout!)
    public Integer background;
    public Integer backgroundEnd;
    public Boolean gradientHorizontal;
    public Integer borderColor;
    public Float borderWidth;
    public Radii radius;
    public Shadow shadow;
    public Integer color;
    public Float opacity;
    public Integer fontSize;
    public Integer transitionMs;
    public Boolean ellipsis;
    /** 玻璃：填充色占多少（0～1），越小越透；不写就是普通的底。 */
    public Float glass;
    /** 液态玻璃边缘折射多强，1 是标准，0 只有磨砂。 */
    public Float lens;

    // Semantic var references resolved during cascade
    public String backgroundVar, borderColorVar, colorVar, radiusVar;

    public Style copy() {
        Style s = new Style();
        s.mergeFrom(this);
        return s;
    }

    /** 将 {@code other} 中已显式设置的字段覆盖到当前样式。 */
    public void mergeFrom(Style other) {
        if (other == null) return;
        if (other.display != null) this.display = other.display;
        if (other.direction != null) this.direction = other.direction;
        if (other.wrap != null) this.wrap = other.wrap;
        if (other.alignItems != null) this.alignItems = other.alignItems;
        if (other.alignSelf != null) this.alignSelf = other.alignSelf;
        if (other.justifyContent != null) this.justifyContent = other.justifyContent;
        if (other.position != null) this.position = other.position;
        if (other.overflow != null) this.overflow = other.overflow;
        if (other.width != null) this.width = other.width;
        if (other.height != null) this.height = other.height;
        if (other.minWidth != null) this.minWidth = other.minWidth;
        if (other.maxWidth != null) this.maxWidth = other.maxWidth;
        if (other.minHeight != null) this.minHeight = other.minHeight;
        if (other.maxHeight != null) this.maxHeight = other.maxHeight;
        if (other.basis != null) this.basis = other.basis;
        if (other.top != null) this.top = other.top;
        if (other.right != null) this.right = other.right;
        if (other.bottom != null) this.bottom = other.bottom;
        if (other.left != null) this.left = other.left;
        if (other.grow != null) this.grow = other.grow;
        if (other.shrink != null) this.shrink = other.shrink;
        if (other.gap != null) this.gap = other.gap;
        if (other.rowGap != null) this.rowGap = other.rowGap;
        if (other.colGap != null) this.colGap = other.colGap;
        if (other.aspectRatio != null) this.aspectRatio = other.aspectRatio;
        if (other.padding != null) this.padding = other.padding;
        if (other.margin != null) this.margin = other.margin;
        if (other.gridColumns != null) this.gridColumns = other.gridColumns.clone();
        if (other.gridAutoMin != null) this.gridAutoMin = other.gridAutoMin;
        if (other.zIndex != null) this.zIndex = other.zIndex;

        if (other.background != null) { this.background = other.background; this.backgroundVar = null; }
        if (other.backgroundVar != null) { this.backgroundVar = other.backgroundVar; this.background = null; }
        if (other.backgroundEnd != null) this.backgroundEnd = other.backgroundEnd;
        if (other.gradientHorizontal != null) this.gradientHorizontal = other.gradientHorizontal;
        if (other.borderColor != null) { this.borderColor = other.borderColor; this.borderColorVar = null; }
        if (other.borderColorVar != null) { this.borderColorVar = other.borderColorVar; this.borderColor = null; }
        if (other.borderWidth != null) this.borderWidth = other.borderWidth;
        if (other.radius != null) { this.radius = other.radius; this.radiusVar = null; }
        if (other.radiusVar != null) { this.radiusVar = other.radiusVar; this.radius = null; }
        if (other.shadow != null) this.shadow = other.shadow;
        if (other.color != null) { this.color = other.color; this.colorVar = null; }
        if (other.colorVar != null) { this.colorVar = other.colorVar; this.color = null; }
        if (other.opacity != null) this.opacity = other.opacity;
        if (other.fontSize != null) this.fontSize = other.fontSize;
        if (other.transitionMs != null) this.transitionMs = other.transitionMs;
        if (other.ellipsis != null) this.ellipsis = other.ellipsis;
        if (other.glass != null) this.glass = other.glass;
        if (other.lens != null) this.lens = other.lens;
    }

    /** 两个已解析样式的布局属性是否完全一致（用于在悬停仅改颜色时跳过布局）。 */
    public boolean layoutEquals(Style o) {
        if (this == o) return true;
        if (o == null) return false;
        return display == o.display
                && direction == o.direction
                && Objects.equals(wrap, o.wrap)
                && alignItems == o.alignItems
                && alignSelf == o.alignSelf
                && justifyContent == o.justifyContent
                && position == o.position
                && overflow == o.overflow
                && Objects.equals(width, o.width)
                && Objects.equals(height, o.height)
                && Objects.equals(minWidth, o.minWidth)
                && Objects.equals(maxWidth, o.maxWidth)
                && Objects.equals(minHeight, o.minHeight)
                && Objects.equals(maxHeight, o.maxHeight)
                && Objects.equals(basis, o.basis)
                && Objects.equals(top, o.top)
                && Objects.equals(right, o.right)
                && Objects.equals(bottom, o.bottom)
                && Objects.equals(left, o.left)
                && Objects.equals(grow, o.grow)
                && Objects.equals(shrink, o.shrink)
                && Objects.equals(gap, o.gap)
                && Objects.equals(rowGap, o.rowGap)
                && Objects.equals(colGap, o.colGap)
                && Objects.equals(aspectRatio, o.aspectRatio)
                && Objects.equals(padding, o.padding)
                && Objects.equals(margin, o.margin)
                && java.util.Arrays.equals(gridColumns, o.gridColumns)
                && Objects.equals(gridAutoMin, o.gridAutoMin)
                && Objects.equals(fontSize, o.fontSize);
    }

    // ---- Fluent setters ----
    public Style display(Display v) { this.display = v; return this; }
    public Style direction(Direction v) { this.direction = v; return this; }
    public Style wrap(boolean v) { this.wrap = v; return this; }
    public Style alignItems(Align v) { this.alignItems = v; return this; }
    public Style alignSelf(Align v) { this.alignSelf = v; return this; }
    public Style justifyContent(Justify v) { this.justifyContent = v; return this; }
    public Style position(Position v) { this.position = v; return this; }
    public Style overflow(Overflow v) { this.overflow = v; return this; }
    public Style width(float px) { this.width = Length.px(px); return this; }
    public Style width(Length v) { this.width = v; return this; }
    public Style height(float px) { this.height = Length.px(px); return this; }
    public Style height(Length v) { this.height = v; return this; }
    public Style minWidth(float px) { this.minWidth = Length.px(px); return this; }
    public Style maxWidth(float px) { this.maxWidth = Length.px(px); return this; }
    public Style minHeight(float px) { this.minHeight = Length.px(px); return this; }
    public Style maxHeight(float px) { this.maxHeight = Length.px(px); return this; }
    public Style basis(Length v) { this.basis = v; return this; }
    public Style top(float px) { this.top = Length.px(px); return this; }
    public Style right(float px) { this.right = Length.px(px); return this; }
    public Style bottom(float px) { this.bottom = Length.px(px); return this; }
    public Style left(float px) { this.left = Length.px(px); return this; }
    public Style grow(float v) { this.grow = v; return this; }
    public Style shrink(float v) { this.shrink = v; return this; }
    public Style gap(float px) { this.gap = px; return this; }
    public Style rowGap(float px) { this.rowGap = px; return this; }
    public Style colGap(float px) { this.colGap = px; return this; }
    public Style aspectRatio(float r) { this.aspectRatio = r; return this; }
    public Style padding(float all) { this.padding = Edges.all(all); return this; }
    public Style padding(float x, float y) { this.padding = Edges.xy(x, y); return this; }
    public Style padding(float t, float r, float b, float l) { this.padding = new Edges(t, r, b, l); return this; }
    public Style margin(float all) { this.margin = Edges.all(all); return this; }
    public Style margin(float x, float y) { this.margin = Edges.xy(x, y); return this; }
    public Style margin(float t, float r, float b, float l) { this.margin = new Edges(t, r, b, l); return this; }
    public Style gridColumns(Length... cols) { this.gridColumns = cols; return this; }
    public Style gridAutoMin(float minPx) { this.gridAutoMin = minPx; return this; }
    public Style zIndex(int z) { this.zIndex = z; return this; }

    public Style background(int argb) { this.background = argb; this.backgroundVar = null; return this; }
    public Style backgroundGradient(int startArgb, int endArgb, boolean horizontal) {
        this.background = startArgb;
        this.backgroundEnd = endArgb;
        this.gradientHorizontal = horizontal;
        this.backgroundVar = null;
        return this;
    }
    public Style border(float width, int argb) { this.borderWidth = width; this.borderColor = argb; this.borderColorVar = null; return this; }
    public Style radius(float r) { this.radius = Radii.all(r); this.radiusVar = null; return this; }
    public Style radius(float tl, float tr, float br, float bl) { this.radius = new Radii(tl, tr, br, bl); this.radiusVar = null; return this; }
    public Style shadow(float ox, float oy, float blur, int argb) { this.shadow = new Shadow(ox, oy, blur, argb); return this; }
    public Style color(int argb) { this.color = argb; this.colorVar = null; return this; }
    public Style opacity(float a) { this.opacity = a; return this; }
    public Style fontSize(int px) { this.fontSize = px; return this; }
    public Style transitionMs(int ms) { this.transitionMs = ms; return this; }
    public Style glass(float fill, float lens) { this.glass = fill; this.lens = lens; return this; }
    public Style ellipsis(boolean v) { this.ellipsis = v; return this; }

    // Effective helpers
    public float effGap() { return gap != null ? gap : 0f; }
    public float effRowGap() { return rowGap != null ? rowGap : effGap(); }
    public float effColGap() { return colGap != null ? colGap : effGap(); }
    public Edges effPadding() { return padding != null ? padding : Edges.ZERO; }
    public Edges effMargin() { return margin != null ? margin : Edges.ZERO; }
    public Radii effRadius() { return radius != null ? radius : Radii.ZERO; }
    public Shadow effShadow() { return shadow != null ? shadow : Shadow.NONE; }
    public float effGrow() { return grow != null ? grow : 0f; }
    public float effShrink() { return shrink != null ? shrink : 1f; }
    public float effOpacity() { return opacity != null ? opacity : 1f; }
    public int effFontSize() { return fontSize != null ? fontSize : 12; }
    public Display effDisplay() { return display != null ? display : Display.FLEX; }
    public Direction effDirection() { return direction != null ? direction : Direction.COLUMN; }
    public Align effAlignItems() { return alignItems != null ? alignItems : Align.STRETCH; }
    public Justify effJustifyContent() { return justifyContent != null ? justifyContent : Justify.START; }
    public Position effPosition() { return position != null ? position : Position.RELATIVE; }
    public Overflow effOverflow() { return overflow != null ? overflow : Overflow.VISIBLE; }
}
