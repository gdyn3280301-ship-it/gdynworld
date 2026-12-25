package com.gaodynasty.gdynworld.internal.client.uikit.layout;

import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.Style.Align;
import com.gaodynasty.gdynworld.api.ui.Style.Direction;
import com.gaodynasty.gdynworld.api.ui.Style.Display;
import com.gaodynasty.gdynworld.api.ui.Style.Edges;
import com.gaodynasty.gdynworld.api.ui.Style.Justify;
import com.gaodynasty.gdynworld.api.ui.Style.Length;
import com.gaodynasty.gdynworld.api.ui.Style.Position;
import com.gaodynasty.gdynworld.api.ui.Style.Unit;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;

import java.util.ArrayList;
import java.util.List;

/**
 * 纯 Java 布局引擎（Flex / Grid / Stack / Absolute + 虚拟列表 + 物理像素对齐）。
 * <p>不依赖任何 Minecraft 类，可离线跑全套单元测试。
 */
public final class LayoutEngine {
    private final TextMeasure textMeasure;
    private final float guiScale;
    private int laidOutCount;

    public LayoutEngine(TextMeasure textMeasure, float guiScale) {
        this.textMeasure = textMeasure;
        this.guiScale = guiScale > 0f ? guiScale : 1f;
    }

    public int layout(UiNode root, float availW, float availH) {
        laidOutCount = 0;
        if (root == null) return 0;
        layoutNode(root, 0f, 0f, availW, availH, Float.NaN, Float.NaN);
        for (UiNode c : root.children) if (c.moveX != 0 || c.moveY != 0) move(c, root);
        return laidOutCount;
    }

    /** 玩家拖开的窗口：整棵挪过去，不出屏幕。 */
    private void move(UiNode n, UiNode root) {
        n.moveX = snap(Math.clamp(n.moveX, Math.min(0, -n.box.x), Math.max(0, root.box.w - n.box.w - n.box.x)));
        n.moveY = snap(Math.clamp(n.moveY, Math.min(0, -n.box.y), Math.max(0, root.box.h - n.box.h - n.box.y)));
        shift(n, n.moveX, n.moveY);
    }

    private static void shift(UiNode n, float dx, float dy) {
        n.box.x += dx;
        n.box.y += dy;
        for (UiNode c : n.children) shift(c, dx, dy);
    }

    private float snap(float v) {
        return LayoutBox.snap(v, guiScale);
    }

    private void layoutNode(UiNode node, float x, float y, float availW, float availH,
                            float forcedW, float forcedH) {
        Style s = node.computedStyle != null ? node.computedStyle : node.inlineStyle;
        if (s.effDisplay() == Display.NONE) {
            node.box.x = node.box.y = node.box.w = node.box.h = 0f;
            node.box.contentW = node.box.contentH = 0f;
            node.dirty &= ~UiNode.DIRTY_LAYOUT;
            return;
        }

        float w = !Float.isNaN(forcedW) ? forcedW : resolveSize(s.width, availW, Float.NaN);
        float h = !Float.isNaN(forcedH) ? forcedH : resolveSize(s.height, availH, Float.NaN);

        // Apply aspectRatio if one dimension is known
        if (s.aspectRatio != null && s.aspectRatio > 0f) {
            if (!Float.isNaN(w) && Float.isNaN(h)) h = w / s.aspectRatio;
            else if (Float.isNaN(w) && !Float.isNaN(h)) w = h * s.aspectRatio;
        }

        // Intrinsic size for leaf nodes or auto-sized containers
        if (Float.isNaN(w) || Float.isNaN(h)) {
            float[] intr = measureIntrinsic(node, Float.isNaN(w) ? availW : w, Float.isNaN(h) ? availH : h);
            if (Float.isNaN(w)) w = intr[0];
            if (Float.isNaN(h)) h = intr[1];
        }

        // 外层定好的已经按外层的大小限过了，再按自己的大小限一次百分比会越缩越小
        if (Float.isNaN(forcedW)) w = clampSize(w, s.minWidth, s.maxWidth, availW);
        if (Float.isNaN(forcedH)) h = clampSize(h, s.minHeight, s.maxHeight, availH);

        // Re-apply aspectRatio after clamping if one axis was originally auto
        if (s.aspectRatio != null && s.aspectRatio > 0f) {
            if (s.width != null && !s.width.isAuto() && (s.height == null || s.height.isAuto())) {
                h = clampSize(w / s.aspectRatio, s.minHeight, s.maxHeight, availH);
            } else if (s.height != null && !s.height.isAuto() && (s.width == null || s.width.isAuto())) {
                w = clampSize(h * s.aspectRatio, s.minWidth, s.maxWidth, availW);
            }
        }

        float sx = snap(x);
        float sy = snap(y);
        float sw = Math.max(0f, snap(x + w) - sx);
        float sh = Math.max(0f, snap(y + h) - sy);
        if (!node.subtreeDirty && (node.dirty & UiNode.DIRTY_LAYOUT) == 0
                && node.box.x == sx && node.box.y == sy && node.box.w == sw && node.box.h == sh) {
            return;
        }
        laidOutCount++;
        node.box.x = sx;
        node.box.y = sy;
        node.box.w = sw;
        node.box.h = sh;

        Edges pad = s.effPadding();
        float innerX = sx + pad.left();
        float innerY = sy + pad.top();
        float innerW = Math.max(0f, node.box.w - pad.horizontal());
        float innerH = Math.max(0f, node.box.h - pad.vertical());

        if ("collapsible".equals(node.type)) {
            float headerH = 24f;
            if (!node.checked) {
                for (UiNode c : node.children) {
                    c.box.x = c.box.y = c.box.w = c.box.h = 0f;
                }
                node.box.contentW = innerW;
                node.box.contentH = headerH;
            } else {
                layoutFlex(node, s, innerX, innerY + headerH, innerW, Math.max(0f, innerH - headerH));
                node.box.contentH += headerH;
            }
        } else if ("list".equals(node.type) && node.virtualItems != null) {
            layoutVirtualList(node, innerX, innerY, innerW, innerH);
        } else if (s.effDisplay() == Display.GRID) {
            layoutGrid(node, s, innerX, innerY, innerW, innerH);
        } else if (s.effDisplay() == Display.STACK) {
            layoutStack(node, innerX, innerY, innerW, innerH);
        } else {
            layoutFlex(node, s, innerX, innerY, innerW, innerH);
        }

        // Absolute positioned children relative to this container's padding box
        for (UiNode c : node.children) {
            Style cs = c.computedStyle != null ? c.computedStyle : c.inlineStyle;
            if (cs.effDisplay() == Display.NONE || cs.effPosition() != Position.ABSOLUTE) continue;
            layoutAbsolute(c, cs, sx, sy, node.box.w, node.box.h);
        }

        if (s.effOverflow() == Style.Overflow.SCROLL && !node.children.isEmpty()) node.box.contentH += pad.vertical();
        if (!node.type.equals("textfield") && !node.type.equals("textarea") && !node.type.equals("code-editor")) node.clampScroll();
        node.dirty &= ~UiNode.DIRTY_LAYOUT;
    }

    private void layoutVirtualList(UiNode node, float innerX, float innerY, float innerW, float innerH) {
        int rowH = Math.max(8, node.virtualItemHeight);
        int total = node.virtualItems.size();
        node.box.contentW = innerW;
        node.box.contentH = total * (float) rowH;
        for (int i = 0; i < node.children.size(); i++) {
            UiNode row = node.children.get(i);
            float ry = innerY + (node.virtualStartIndex + i) * (float) rowH;
            layoutNode(row, innerX, ry, innerW, rowH, innerW, rowH);
        }
    }

    private void layoutStack(UiNode node, float innerX, float innerY, float innerW, float innerH) {
        float maxW = 0f, maxH = 0f;
        for (UiNode c : node.children) {
            Style cs = c.computedStyle != null ? c.computedStyle : c.inlineStyle;
            if (cs.effDisplay() == Display.NONE || cs.effPosition() == Position.ABSOLUTE) continue;
            Edges m = cs.effMargin();
            layoutNode(c, innerX + m.left(), innerY + m.top(),
                    Math.max(0f, innerW - m.horizontal()), Math.max(0f, innerH - m.vertical()),
                    Float.NaN, Float.NaN);
            maxW = Math.max(maxW, c.box.w + m.horizontal());
            maxH = Math.max(maxH, c.box.h + m.vertical());
        }
        node.box.contentW = maxW;
        node.box.contentH = maxH;
    }

    private void layoutAbsolute(UiNode c, Style cs, float px, float py, float pw, float ph) {
        float cw = resolveSize(cs.width, pw, Float.NaN);
        float ch = resolveSize(cs.height, ph, Float.NaN);
        float left = resolveSize(cs.left, pw, Float.NaN);
        float right = resolveSize(cs.right, pw, Float.NaN);
        float top = resolveSize(cs.top, ph, Float.NaN);
        float bottom = resolveSize(cs.bottom, ph, Float.NaN);

        if (Float.isNaN(cw) && !Float.isNaN(left) && !Float.isNaN(right)) {
            cw = Math.max(0f, pw - left - right);
        }
        if (Float.isNaN(ch) && !Float.isNaN(top) && !Float.isNaN(bottom)) {
            ch = Math.max(0f, ph - top - bottom);
        }
        if (Float.isNaN(cw) || Float.isNaN(ch)) {
            float[] intr = measureIntrinsic(c, Float.isNaN(cw) ? pw : cw, Float.isNaN(ch) ? ph : ch);
            if (Float.isNaN(cw)) cw = intr[0];
            if (Float.isNaN(ch)) ch = intr[1];
        }
        cw = clampSize(cw, cs.minWidth, cs.maxWidth, pw);
        ch = clampSize(ch, cs.minHeight, cs.maxHeight, ph);

        float cx = !Float.isNaN(left) ? px + left : (!Float.isNaN(right) ? px + pw - right - cw : px);
        float cy = !Float.isNaN(top) ? py + top : (!Float.isNaN(bottom) ? py + ph - bottom - ch : py);
        layoutNode(c, cx, cy, pw, ph, cw, ch);
    }

    private void layoutFlex(UiNode node, Style s, float innerX, float innerY, float innerW, float innerH) {
        boolean isRow = s.effDirection() == Direction.ROW;
        boolean wrap = Boolean.TRUE.equals(s.wrap);
        float mainAvail = isRow ? innerW : innerH;
        float crossAvail = isRow ? innerH : innerW;
        float mainGap = isRow ? s.effColGap() : s.effRowGap();
        float crossGap = isRow ? s.effRowGap() : s.effColGap();

        List<UiNode> flow = new ArrayList<>();
        for (UiNode c : node.children) {
            Style cs = c.computedStyle != null ? c.computedStyle : c.inlineStyle;
            if (cs.effDisplay() == Display.NONE || cs.effPosition() == Position.ABSOLUTE) continue;
            flow.add(c);
        }
        if (flow.isEmpty()) {
            node.box.contentW = 0f;
            node.box.contentH = 0f;
            return;
        }

        // Measure base main/cross sizes for each flow child
        int n = flow.size();
        float[] baseMain = new float[n];
        float[] baseCross = new float[n];
        float[] marginMain = new float[n];
        float[] marginCross = new float[n];

        for (int i = 0; i < n; i++) {
            UiNode c = flow.get(i);
            Style cs = c.computedStyle != null ? c.computedStyle : c.inlineStyle;
            Edges m = cs.effMargin();
            marginMain[i] = isRow ? m.horizontal() : m.vertical();
            marginCross[i] = isRow ? m.vertical() : m.horizontal();

            Length mainLen = cs.basis != null && !cs.basis.isAuto() ? cs.basis : (isRow ? cs.width : cs.height);
            Length crossLen = isRow ? cs.height : cs.width;

            float mw = resolveSize(mainLen, mainAvail, Float.NaN);
            float cw = resolveSize(crossLen, crossAvail, Float.NaN);
            if (Float.isNaN(mw) || Float.isNaN(cw)) {
                float probeW = isRow ? (Float.isNaN(mw) ? mainAvail : mw) : (Float.isNaN(cw) ? crossAvail : cw);
                float probeH = isRow ? (Float.isNaN(cw) ? crossAvail : cw) : (Float.isNaN(mw) ? mainAvail : mw);
                float[] intr = measureIntrinsic(c, probeW, probeH);
                if (Float.isNaN(mw)) mw = isRow ? intr[0] : intr[1];
                if (Float.isNaN(cw)) cw = isRow ? intr[1] : intr[0];
            }
            if (isRow) {
                mw = clampSize(mw, cs.minWidth, cs.maxWidth, mainAvail);
                cw = clampSize(cw, cs.minHeight, cs.maxHeight, crossAvail);
            } else {
                mw = clampSize(mw, cs.minHeight, cs.maxHeight, mainAvail);
                cw = clampSize(cw, cs.minWidth, cs.maxWidth, crossAvail);
            }
            baseMain[i] = mw;
            baseCross[i] = cw;
        }

        // Partition into lines
        List<int[]> lines = new ArrayList<>();
        int start = 0;
        while (start < n) {
            int end = start + 1;
            float used = baseMain[start] + marginMain[start];
            if (wrap) {
                while (end < n) {
                    float nextNeed = used + mainGap + baseMain[end] + marginMain[end];
                    if (nextNeed > mainAvail + 0.01f) break;
                    used = nextNeed;
                    end++;
                }
            } else {
                end = n;
            }
            lines.add(new int[]{start, end});
            start = end;
        }

        float crossCursor = 0f;
        float maxMainExtent = 0f;

        for (int li = 0; li < lines.size(); li++) {
            int from = lines.get(li)[0];
            int to = lines.get(li)[1];
            int count = to - from;
            float gapsTotal = Math.max(0, count - 1) * mainGap;

            float sumMain = gapsTotal;
            float sumGrow = 0f;
            float sumShrink = 0f;
            float lineCross = 0f;
            for (int i = from; i < to; i++) {
                Style cs = flow.get(i).computedStyle != null ? flow.get(i).computedStyle : flow.get(i).inlineStyle;
                sumMain += baseMain[i] + marginMain[i];
                sumGrow += cs.effGrow();
                sumShrink += cs.effShrink() * Math.max(1f, baseMain[i]);
                lineCross = Math.max(lineCross, baseCross[i] + marginCross[i]);
            }
            if (lines.size() == 1 && !Float.isNaN(crossAvail) && crossAvail > 0f) {
                lineCross = isRow ? Math.max(lineCross, crossAvail) : crossAvail;   // 竖排：谁太宽谁自己缩，不把整列撑宽
            }

            float free = mainAvail - sumMain;
            // 可以滚的方向放不下就滚，不压扁里面的
            if (free < 0f && !isRow && s.effOverflow() == Style.Overflow.SCROLL) free = 0f;
            float[] finalMain = new float[count];
            for (int k = 0; k < count; k++) {
                int i = from + k;
                Style cs = flow.get(i).computedStyle != null ? flow.get(i).computedStyle : flow.get(i).inlineStyle;
                float m = baseMain[i];
                if (free > 0f && sumGrow > 0f) {
                    m += free * (cs.effGrow() / sumGrow);
                }
                if (isRow) m = clampSize(m, cs.minWidth, cs.maxWidth, mainAvail);
                else m = clampSize(m, cs.minHeight, cs.maxHeight, mainAvail);
                finalMain[k] = m;
            }

            if (free < 0f) shrink(flow, from, finalMain, marginMain, mainAvail - gapsTotal, isRow, crossAvail);
            if (isRow) {
                // 变窄的文字会多几行
                lineCross = 0f;
                for (int k = 0; k < count; k++) {
                    int i = from + k;
                    UiNode c = flow.get(i);
                    Style cs = c.computedStyle != null ? c.computedStyle : c.inlineStyle;
                    if (Math.abs(finalMain[k] - baseMain[i]) > 0.5f && (cs.height == null || cs.height.isAuto()))
                        baseCross[i] = clampSize(measureIntrinsic(c, finalMain[k], crossAvail)[1], cs.minHeight, cs.maxHeight, crossAvail);
                    lineCross = Math.max(lineCross, baseCross[i] + marginCross[i]);
                }
                if (lines.size() == 1) lineCross = Math.max(lineCross, crossAvail);
            }

            // Recompute remaining space after flex for justify-content
            float actualUsed = gapsTotal;
            for (int k = 0; k < count; k++) actualUsed += finalMain[k] + marginMain[from + k];
            float leftover = Math.max(0f, mainAvail - actualUsed);

            Justify justify = s.effJustifyContent();
            float mainCursor = 0f;
            float extraGap = mainGap;
            switch (justify) {
                case CENTER -> mainCursor = leftover * 0.5f;
                case END -> mainCursor = leftover;
                case SPACE_BETWEEN -> {
                    if (count > 1) extraGap = mainGap + leftover / (count - 1);
                }
                case SPACE_AROUND -> {
                    float slot = leftover / count;
                    mainCursor = slot * 0.5f;
                    extraGap = mainGap + slot;
                }
                case SPACE_EVENLY -> {
                    float slot = leftover / (count + 1);
                    mainCursor = slot;
                    extraGap = mainGap + slot;
                }
                default -> {}
            }

            for (int k = 0; k < count; k++) {
                int i = from + k;
                UiNode c = flow.get(i);
                Style cs = c.computedStyle != null ? c.computedStyle : c.inlineStyle;
                Edges m = cs.effMargin();
                Align align = cs.alignSelf != null ? cs.alignSelf : s.effAlignItems();

                float childCross = baseCross[i];
                Length explicitCross = isRow ? cs.height : cs.width;
                if (align == Align.STRETCH && (explicitCross == null || explicitCross.isAuto())) {
                    float line = lineCross;
                    // 横排只有这么高时，里面能滚的就滚，不把自己撑出去
                    if (isRow && lines.size() == 1 && crossAvail > 0f && line > crossAvail) line = Math.max(crossAvail, Math.min(line, floor(c, false, finalMain[k]) + marginCross[i]));
                    childCross = Math.max(0f, line - marginCross[i]);
                    if (isRow) childCross = clampSize(childCross, cs.minHeight, cs.maxHeight, crossAvail);
                    else childCross = clampSize(childCross, cs.minWidth, cs.maxWidth, crossAvail);
                }
                float crossOffset = switch (align) {
                    case CENTER -> (lineCross - (childCross + marginCross[i])) * 0.5f;
                    case END -> lineCross - (childCross + marginCross[i]);
                    default -> 0f;
                };

                float cx = isRow
                        ? innerX + mainCursor + m.left()
                        : innerX + crossCursor + crossOffset + m.left();
                float cy = isRow
                        ? innerY + crossCursor + crossOffset + m.top()
                        : innerY + mainCursor + m.top();
                float cw = isRow ? finalMain[k] : childCross;
                float ch = isRow ? childCross : finalMain[k];

                layoutNode(c, cx, cy, cw, ch, cw, ch);
                mainCursor += finalMain[k] + marginMain[i] + extraGap;
            }

            maxMainExtent = Math.max(maxMainExtent, actualUsed);
            crossCursor += lineCross + (li + 1 < lines.size() ? crossGap : 0f);
        }

        node.box.contentW = isRow ? maxMainExtent : crossCursor;
        node.box.contentH = isRow ? crossCursor : maxMainExtent;
    }

    /** 放不下时按比例压，每个最多压到 {@link #floor}，压不动的份额分给别的。 */
    private void shrink(List<UiNode> flow, int from, float[] main, float[] margin, float avail, boolean isRow, float cross) {
        int n = main.length;
        boolean[] done = new boolean[n];
        while (true) {
            float used = 0f, weight = 0f;
            for (int k = 0; k < n; k++) {
                used += main[k] + margin[from + k];
                if (!done[k]) weight += styleOf(flow.get(from + k)).effShrink() * Math.max(1f, main[k]);
            }
            if (used <= avail + 0.01f || weight <= 0f) return;
            float over = used - avail;
            boolean stuck = false;
            float[] next = main.clone();
            for (int k = 0; k < n; k++) {
                if (done[k]) continue;
                UiNode c = flow.get(from + k);
                float want = main[k] - over * styleOf(c).effShrink() * Math.max(1f, main[k]) / weight;
                float low = Math.min(main[k], floor(c, isRow, cross));
                next[k] = Math.max(want, low);
                if (want < low) {
                    done[k] = stuck = true;
                    main[k] = low;
                }
            }
            if (!stuck) {
                System.arraycopy(next, 0, main, 0, n);
                return;
            }
        }
    }

    private static Style styleOf(UiNode n) { return n.computedStyle != null ? n.computedStyle : n.inlineStyle; }

    /** 最小能压到多少：字、按钮不能压没，能滚的可以。 */
    private float floor(UiNode node, boolean width, float cross) {
        Style s = styleOf(node);
        if (s.effDisplay() == Display.NONE || s.effPosition() == Position.ABSOLUTE) return 0f;
        Length fixed = width ? s.width : s.height, min = width ? s.minWidth : s.minHeight;
        float least = min == null || min.unit() != Unit.PX ? 0f : min.value();
        float cap = fixed != null && fixed.unit() == Unit.PX ? fixed.value() : Float.MAX_VALUE;
        if (s.effOverflow() != Style.Overflow.VISIBLE || node.type.equals("spacer") || !width && node.type.equals("list") && node.virtualItems != null || node.type.equals("skeleton")) return Math.min(cap, least);
        float content;
        Edges pad = s.effPadding();
        if (node.type.equals("text")) content = width ? Math.min(28f, measureIntrinsic(node, Float.NaN, Float.NaN)[0]) : measureIntrinsic(node, cross, Float.NaN)[1];
        else if (width && (node.type.equals("tabs") || node.type.equals("segmented"))) content = 30f * (node.optionLabels == null ? 1 : node.optionLabels.size());
        else if (node.children.isEmpty()) content = fills(node.type) && width ? least : measureIntrinsic(node, width ? Float.NaN : cross, Float.NaN)[width ? 0 : 1];
        else {
            boolean along = (s.effDirection() == Direction.ROW) == width && s.effDisplay() == Display.FLEX && !Boolean.TRUE.equals(s.wrap);
            float gap = width ? s.effColGap() : s.effRowGap(), sum = node.type.equals("collapsible") && !width ? 24f : 0f, most = 0f;
            if (node.type.equals("collapsible") && !node.checked) return Math.min(cap, sum + pad.vertical());
            boolean lines = Boolean.TRUE.equals(s.wrap) && s.effDirection() == Direction.ROW;
            if (!width && (lines || s.effDisplay() == Display.GRID)) return Math.min(cap, Math.max(least, measureIntrinsic(node, cross, Float.NaN)[1]));
            int count = 0;
            for (UiNode c : node.children) {
                Style cs = styleOf(c);
                if (cs.effDisplay() == Display.NONE || cs.effPosition() == Position.ABSOLUTE) continue;
                Edges m = cs.effMargin();
                float v = floor(c, width, width ? cross : Math.max(0f, cross - pad.horizontal())) + (width ? m.horizontal() : m.vertical());
                sum += v + (count++ > 0 ? gap : 0f);
                most = Math.max(most, v);
            }
            content = (along ? sum : Math.max(most, along ? 0 : node.type.equals("collapsible") ? sum : most)) + (width ? pad.horizontal() : pad.vertical());
        }
        return Math.min(cap, Math.max(least, content));
    }

    /** 这些控件有多宽占多宽，自己没有「正好」的宽度。 */
    private static boolean fills(String type) {
        return switch (type) {
            case "textfield", "textarea", "slider", "progress", "dropdown", "code-editor", "graph-view", "timeline", "line-chart", "list", "divider", "image", "entity-preview", "colorpicker", "curve-editor", "gradient-editor" -> true;
            default -> false;
        };
    }

    private void layoutGrid(UiNode node, Style s, float innerX, float innerY, float innerW, float innerH) {
        List<UiNode> flow = new ArrayList<>();
        for (UiNode c : node.children) {
            Style cs = c.computedStyle != null ? c.computedStyle : c.inlineStyle;
            if (cs.effDisplay() == Display.NONE || cs.effPosition() == Position.ABSOLUTE) continue;
            flow.add(c);
        }
        if (flow.isEmpty()) {
            node.box.contentW = 0f;
            node.box.contentH = 0f;
            return;
        }

        float colGap = s.effColGap();
        float rowGap = s.effRowGap();

        // Determine column tracks
        Length[] defs;
        if (s.gridAutoMin != null && s.gridAutoMin > 0f) {
            int cols = Math.max(1, (int) Math.floor((innerW + colGap) / (s.gridAutoMin + colGap)));
            defs = new Length[cols];
            for (int i = 0; i < cols; i++) defs[i] = Length.fr(1f);
        } else if (s.gridColumns != null && s.gridColumns.length > 0) {
            defs = s.gridColumns;
        } else {
            defs = new Length[]{Length.fr(1f)};
        }

        int cols = defs.length;
        float[] colW = new float[cols];
        float usedW = Math.max(0, cols - 1) * colGap;
        float totalFr = 0f;

        for (int c = 0; c < cols; c++) {
            Length d = defs[c];
            if (d.unit() == Unit.PX) {
                colW[c] = d.value();
                usedW += colW[c];
            } else if (d.unit() == Unit.PERCENT) {
                colW[c] = innerW * (d.value() / 100f);
                usedW += colW[c];
            } else if (d.unit() == Unit.AUTO) {
                float maxC = 0f;
                for (int idx = c; idx < flow.size(); idx += cols) {
                    float[] intr = measureIntrinsic(flow.get(idx), innerW, innerH);
                    maxC = Math.max(maxC, intr[0]);
                }
                colW[c] = maxC;
                usedW += colW[c];
            } else if (d.unit() == Unit.FR) {
                totalFr += Math.max(0f, d.value());
            }
        }
        float remW = Math.max(0f, innerW - usedW);
        if (totalFr > 0f) {
            for (int c = 0; c < cols; c++) {
                if (defs[c].unit() == Unit.FR) {
                    colW[c] = remW * (defs[c].value() / totalFr);
                }
            }
        }

        int rows = (flow.size() + cols - 1) / cols;
        float yCursor = 0f;
        float totalColW = Math.max(0, cols - 1) * colGap;
        for (float w : colW) totalColW += w;

        for (int r = 0; r < rows; r++) {
            float rowH = 0f;
            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                if (idx >= flow.size()) break;
                UiNode child = flow.get(idx);
                Style cs = child.computedStyle != null ? child.computedStyle : child.inlineStyle;
                Edges m = cs.effMargin();
                float cellW = Math.max(0f, colW[c] - m.horizontal());
                float ch = resolveSize(cs.height, innerH, Float.NaN);
                if (Float.isNaN(ch)) {
                    ch = measureIntrinsic(child, cellW, innerH)[1];
                }
                ch = clampSize(ch, cs.minHeight, cs.maxHeight, innerH);
                rowH = Math.max(rowH, ch + m.vertical());
            }

            float xCursor = 0f;
            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                if (idx >= flow.size()) break;
                UiNode child = flow.get(idx);
                Style cs = child.computedStyle != null ? child.computedStyle : child.inlineStyle;
                Edges m = cs.effMargin();
                float cw = Math.max(0f, colW[c] - m.horizontal());
                float ch = resolveSize(cs.height, rowH, rowH - m.vertical());
                layoutNode(child, innerX + xCursor + m.left(), innerY + yCursor + m.top(), cw, ch, cw, ch);
                xCursor += colW[c] + colGap;
            }
            yCursor += rowH + (r + 1 < rows ? rowGap : 0f);
        }

        node.box.contentW = totalColW;
        node.box.contentH = yCursor;
    }

    private float[] measureIntrinsic(UiNode node, float availW, float availH) {
        Style s = node.computedStyle != null ? node.computedStyle : node.inlineStyle;
        Edges pad = s.effPadding();
        float innerAvailW = Float.isNaN(availW) ? Float.POSITIVE_INFINITY : Math.max(0f, availW - pad.horizontal());

        if ("text".equals(node.type)) {
            boolean one = Boolean.TRUE.equals(s.ellipsis);
            TextMeasure.Size ts = textMeasure.measure(node.text, s.effFontSize(), one ? Float.POSITIVE_INFINITY : innerAvailW);
            return new float[]{ts.width() + pad.horizontal(), ts.height() + pad.vertical()};
        }

        if ("button".equals(node.type) || "textfield".equals(node.type)
                || "numberfield".equals(node.type) || "badge".equals(node.type)) {
            String display = node.text;
            if ("textfield".equals(node.type) && (display == null || display.isEmpty())) {
                display = node.placeholder;
            }
            TextMeasure.Size ts = textMeasure.measure(display, s.effFontSize(), Float.POSITIVE_INFINITY);
            float w = ts.width() + pad.horizontal();
            float h = ts.height() + pad.vertical();
            if ("button".equals(node.type) && !node.iconName.isEmpty() && (display == null || display.isEmpty())) {
                w = Math.max(w, 16f + pad.horizontal());
                h = Math.max(h, 16f + pad.vertical());
            }
            if ("numberfield".equals(node.type)) {
                w = Math.max(w, 64f);
                h = Math.max(h, 24f);
            }
            if ("badge".equals(node.type)) {
                w = Math.max(w, ts.width() + 12f);
                h = Math.max(h, 18f);
            }
            return new float[]{w, h};
        }
        if ("textarea".equals(node.type)) {
            return new float[]{180f, 72f};
        }
        if ("toggle".equals(node.type)) {
            return new float[]{36f, 20f};
        }
        if ("checkbox".equals(node.type) || "radio".equals(node.type)) {
            TextMeasure.Size ts = textMeasure.measure(node.text, s.effFontSize(), Float.POSITIVE_INFINITY);
            return new float[]{22f + ts.width() + pad.horizontal(), Math.max(20f, ts.height() + pad.vertical())};
        }
        if ("slider".equals(node.type)) {
            return new float[]{120f, 20f};
        }
        if ("dropdown".equals(node.type)) {
            TextMeasure.Size ts = textMeasure.measure(node.text, s.effFontSize(), Float.POSITIVE_INFINITY);
            return new float[]{Math.max(88f, ts.width() + 28f + pad.horizontal()), Math.max(24f, ts.height() + pad.vertical())};
        }
        if ("segmented".equals(node.type) || "tabs".equals(node.type)) {
            float totalW = 0f;
            if (node.optionLabels != null) {
                for (String lbl : node.optionLabels) {
                    totalW = Math.max(totalW, textMeasure.measure(lbl, s.effFontSize(), Float.POSITIVE_INFINITY).width() + 20f);
                }
            }
            return new float[]{Math.max(60f, totalW * (node.optionLabels == null ? 0 : node.optionLabels.size()) + pad.horizontal()), "tabs".equals(node.type) ? 28f : 24f};
        }
        if ("progress".equals(node.type)) {
            return new float[]{120f, 6f};
        }
        if ("icon".equals(node.type)) {
            return new float[]{16f, 16f};
        }
        if ("item".equals(node.type)) {
            return new float[]{20f, 20f};
        }
        if ("entity-preview".equals(node.type)) {
            return new float[]{110f, 130f};
        }
        if ("colorpicker".equals(node.type)) {
            return new float[]{160f, 116f};
        }
        if ("curve-editor".equals(node.type)) {
            return new float[]{180f, 104f};
        }
        if ("gradient-editor".equals(node.type)) {
            return new float[]{180f, 40f};
        }
        if ("code-editor".equals(node.type)) {
            return new float[]{280f, 140f};
        }
        if ("graph-view".equals(node.type)) {
            return new float[]{360f, 200f};
        }
        if ("timeline".equals(node.type)) {
            int rows = node.timelineTracks == null ? 2 : Math.max(2, node.timelineTracks.size());
            return new float[]{320f, 22f + rows * 20f};
        }
        if ("line-chart".equals(node.type)) {
            return new float[]{220f, 72f};
        }
        if ("skeleton".equals(node.type)) {
            return new float[]{80f, 16f};
        }
        if ("divider".equals(node.type)) {
            return new float[]{Float.isNaN(availW) ? 0f : availW, 1f};
        }
        if ("collapsible".equals(node.type)) {
            float headerH = 24f;
            if (!node.checked) {
                return new float[]{40f + textMeasure.measure(node.text, s.effFontSize(), Float.POSITIVE_INFINITY).width() + pad.horizontal(), headerH + pad.vertical()};
            }
            // Measure children below header
            float sumH = headerH;
            float maxW = 120f;
            float gap = s.effRowGap();
            for (int i = 0; i < node.children.size(); i++) {
                UiNode c = node.children.get(i);
                float[] ci = measureIntrinsic(c, innerAvailW, availH);
                maxW = Math.max(maxW, ci[0]);
                sumH += ci[1] + (i > 0 ? gap : 0f);
            }
            return new float[]{maxW + pad.horizontal(), sumH + pad.vertical()};
        }
        if ("list".equals(node.type) && node.virtualItems != null) {
            return new float[]{160f,
                    Math.min(Float.isNaN(availH) ? 200f : availH, node.virtualItems.size() * (float) node.virtualItemHeight)};
        }

        // Container intrinsic measurement from flow children
        boolean isRow = s.effDirection() == Direction.ROW;
        float mainGap = isRow ? s.effColGap() : s.effRowGap();
        boolean wraps = isRow && Boolean.TRUE.equals(s.wrap) && s.effDisplay() == Display.FLEX;
        float sumMain = 0f, maxCross = 0f, above = 0f, widest = 0f;
        int flowCount = 0;
        boolean tight = false;
        for (UiNode c : node.children) {
            Style cs = c.computedStyle != null ? c.computedStyle : c.inlineStyle;
            if (cs.effDisplay() == Display.NONE || cs.effPosition() == Position.ABSOLUTE) continue;
            Edges m = cs.effMargin();
            float cw = resolveSize(cs.width, innerAvailW, Float.NaN);
            float ch = resolveSize(cs.height, availH, Float.NaN);
            if (Float.isNaN(cw) || Float.isNaN(ch)) {
                float[] ci = measureIntrinsic(c, Float.isNaN(cw) ? innerAvailW : cw, Float.isNaN(ch) ? availH : ch);
                if (Float.isNaN(cw)) cw = ci[0];
                if (Float.isNaN(ch)) ch = ci[1];
            }
            cw = clampSize(cw, cs.minWidth, cs.maxWidth, innerAvailW) + m.horizontal();
            ch = clampSize(ch, cs.minHeight, cs.maxHeight, availH) + m.vertical();
            if (wraps && flowCount > 0 && sumMain + mainGap + cw > innerAvailW + 0.01f) {   // 换行，和排版时同一个判断
                above += maxCross + s.effRowGap();
                widest = Math.max(widest, sumMain);
                sumMain = maxCross = 0f;
                flowCount = 0;
            }
            if (flowCount > 0) sumMain += mainGap;
            flowCount++;
            if (isRow) {
                if (sumMain + cw > innerAvailW + 0.5f) tight = true;
                sumMain += cw;
                maxCross = Math.max(maxCross, ch);
            } else {
                sumMain += ch;
                maxCross = Math.max(maxCross, cw);
            }
        }
        maxCross += above;
        if (wraps) sumMain = Math.max(widest, sumMain);
        // 一行放不下，压窄以后文字要多几行
        if (tight && !Boolean.TRUE.equals(s.wrap) && s.effDisplay() == Display.FLEX) maxCross = Math.max(maxCross, tightRow(node, innerAvailW, mainGap));
        float w = (isRow ? sumMain : maxCross) + pad.horizontal();
        float h = (isRow ? maxCross : sumMain) + pad.vertical();
        return new float[]{w, h};
    }

    private float tightRow(UiNode node, float avail, float gap) {
        List<UiNode> flow = new ArrayList<>();
        for (UiNode c : node.children) if (styleOf(c).effDisplay() != Display.NONE && styleOf(c).effPosition() != Position.ABSOLUTE) flow.add(c);
        int n = flow.size();
        float[] main = new float[n], margin = new float[n];
        for (int i = 0; i < n; i++) {
            Style cs = styleOf(flow.get(i));
            float w = resolveSize(cs.width, avail, Float.NaN);
            if (Float.isNaN(w)) w = measureIntrinsic(flow.get(i), avail, Float.NaN)[0];
            main[i] = clampSize(w, cs.minWidth, cs.maxWidth, avail);
            margin[i] = cs.effMargin().horizontal();
        }
        shrink(flow, 0, main, margin, avail - Math.max(0, n - 1) * gap, true, Float.NaN);
        float tall = 0f;
        for (int i = 0; i < n; i++) {
            Style cs = styleOf(flow.get(i));
            float h = resolveSize(cs.height, Float.NaN, Float.NaN);
            if (Float.isNaN(h)) h = measureIntrinsic(flow.get(i), main[i], Float.NaN)[1];
            tall = Math.max(tall, clampSize(h, cs.minHeight, cs.maxHeight, Float.NaN) + cs.effMargin().vertical());
        }
        return tall;
    }

    private static float resolveSize(Length len, float ref, float fallback) {
        if (len == null || len.isAuto()) return fallback;
        return switch (len.unit()) {
            case PX -> len.value();
            case PERCENT -> Float.isNaN(ref) ? fallback : ref * (len.value() / 100f);
            default -> fallback;
        };
    }

    private static float clampSize(float v, Length min, Length max, float ref) {
        if (max != null && !max.isAuto()) {
            float hi = resolveSize(max, ref, Float.POSITIVE_INFINITY);
            if (v > hi) v = hi;
        }
        if (min != null && !min.isAuto()) {
            float lo = resolveSize(min, ref, 0f);
            if (v < lo) v = lo;
        }
        return Math.max(0f, v);
    }
}
