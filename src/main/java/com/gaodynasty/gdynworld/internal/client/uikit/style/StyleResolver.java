package com.gaodynasty.gdynworld.internal.client.uikit.style;

import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.Theme;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 样式层叠解析器：
 * <p>优先级从低到高：控件默认 → 主题样式表 → 界面样式表 → 代码内联样式。
 * 同级按选择器具体度、再按声明顺序。仅视觉属性变化时（如悬停变色）不标脏布局！
 */
public final class StyleResolver {
    private static final Comparator<MatchedRule> ORDER = Comparator
            .comparingInt((MatchedRule r) -> r.layer)
            .thenComparingInt(r -> r.rule.selector().specificity())
            .thenComparingInt(r -> r.rule.order());

    private record MatchedRule(int layer, UssParser.Rule rule) {}

    private StyleResolver() {}

    /** 递归解析标脏节点的最终样式，返回发生样式重算的节点数。 */
    public static int resolveTree(UiNode root, Theme theme, UssParser.Sheet themeSheet,
                                  UssParser.Sheet viewSheet, float viewportWidth) {
        if (!root.subtreeDirty) return 0;
        int count = 0;
        if ((root.dirty & UiNode.DIRTY_STYLE) != 0) {
            Style prev = root.computedStyle;
            Style next = resolveOne(root, theme, themeSheet, viewSheet, viewportWidth);
            root.computedStyle = next;
            root.dirty &= ~UiNode.DIRTY_STYLE;
            if (!next.layoutEquals(prev)) {
                root.markDirty(UiNode.DIRTY_LAYOUT | UiNode.DIRTY_PAINT);
            } else {
                root.dirty |= UiNode.DIRTY_PAINT;
            }
            count++;
        }
        for (UiNode c : root.children) {
            count += resolveTree(c, theme, themeSheet, viewSheet, viewportWidth);
        }
        return count;
    }

    public static Style resolveOne(UiNode node, Theme theme, UssParser.Sheet themeSheet,
                                   UssParser.Sheet viewSheet, float viewportWidth) {
        Style out = new Style();
        applyControlDefaults(node, out);

        List<MatchedRule> matched = new ArrayList<>();
        if (themeSheet != null) collectMatches(node, themeSheet, 1, viewportWidth, matched);
        if (viewSheet != null) collectMatches(node, viewSheet, 2, viewportWidth, matched);
        matched.sort(ORDER);
        for (MatchedRule m : matched) {
            out.mergeFrom(m.rule.style());
        }

        // Inline style always beats stylesheets
        out.mergeFrom(node.inlineStyle);

        // 标题、下面的红字要占地方；窗口不超出屏幕，放不下的里面滚
        boolean window = node.type.equals("window") || node.type.equals("dialog");
        if (window) {
            if (!node.text.isEmpty()) out.padding = extra(out.effPadding(), 26f, 0f);
            if (out.maxWidth == null) out.maxWidth = Style.Length.percent(96);
            if (out.maxHeight == null) out.maxHeight = Style.Length.percent(94);
            if (out.overflow == null) out.overflow = Style.Overflow.HIDDEN;
            if (!Float.isNaN(node.sizeW)) {   // 玩家拉过
                out.width(node.sizeW).height(node.sizeH);
                out.maxWidth = out.maxHeight = Style.Length.percent(100);
            }
            if (theme != null && out.glass == null && theme.number("--glass", 0f) > 0) out.glass(theme.number("--glass", 0f), theme.number("--lens", 0f));
        }
        if (node.type.equals("scroll")) {   // 给滚动条留出位置，不压着里面的按钮
            var e = out.effPadding();
            out.padding = new Style.Edges(e.top(), Math.max(e.right(), 9f), e.bottom(), e.left());
        }
        if (!node.errorText.isEmpty()) out.margin = extra(out.effMargin(), 0f, 16f);

        // Resolve CSS var(--name) tokens against theme
        if (theme != null) {
            if (out.backgroundVar != null) {
                out.background = theme.color(out.backgroundVar, 0);
            }
            if (out.colorVar != null) {
                out.color = theme.color(out.colorVar, 0xFFECEDEF);
            }
            if (out.borderColorVar != null) {
                out.borderColor = theme.color(out.borderColorVar, 0);
            }
            if (out.radiusVar != null) {
                out.radius = Style.Radii.all(theme.number(out.radiusVar, 0f));
            }
        }
        return out;
    }

    private static Style.Edges extra(Style.Edges e, float top, float bottom) {
        return new Style.Edges(e.top() + top, e.right(), e.bottom() + bottom, e.left());
    }

    private static void applyControlDefaults(UiNode node, Style s) {
        switch (node.type) {
            case "window" -> {
                s.display(Style.Display.FLEX).direction(Style.Direction.COLUMN).padding(12).gap(8);
                s.backgroundVar = "--surface";
                s.borderColorVar = "--line";
                s.borderWidth = 1f;
                s.radius(8f);
                s.shadow(0f, 6f, 20f, 0x59000000);
            }
            case "button" -> {
                s.display(Style.Display.FLEX).direction(Style.Direction.ROW)
                        .alignItems(Style.Align.CENTER).justifyContent(Style.Justify.CENTER)
                        .minHeight(24).padding(10, 4);
                s.backgroundVar = "--surface-raised";
                s.colorVar = "--text";
                s.borderColorVar = "--line";
                s.borderWidth = 1f;
                s.radius(4f);
            }
            case "textfield", "textarea", "numberfield" -> {
                s.display(Style.Display.FLEX).direction(Style.Direction.ROW)
                        .alignItems(Style.Align.CENTER).minHeight(24).minWidth(64).padding(8, 4);
                s.backgroundVar = "--bg";
                s.colorVar = "--text";
                s.borderColorVar = "--line";
                s.borderWidth = 1f;
                s.radius(4f);
            }
            case "dropdown" -> {
                s.display(Style.Display.FLEX).direction(Style.Direction.ROW)
                        .alignItems(Style.Align.CENTER).minHeight(24).padding(8, 4);
                s.backgroundVar = "--surface-raised";
                s.colorVar = "--text";
                s.borderColorVar = "--line";
                s.borderWidth = 1f;
                s.radius(4f);
            }
            case "segmented" -> {
                s.backgroundVar = "--bg";
                s.borderColorVar = "--line";
                s.borderWidth = 1f;
                s.radius(4f);
                s.padding(2, 2);
            }
            case "tabs" -> {
                s.colorVar = "--text-muted";
            }
            case "badge" -> {
                s.backgroundVar = "--surface-raised";
                s.colorVar = "--text";
                s.radius(9f);
                s.padding(6, 2);
                s.fontSize(11);
            }
            case "dialog" -> {
                s.display(Style.Display.FLEX).direction(Style.Direction.COLUMN).padding(16).gap(12);
                s.backgroundVar = "--surface";
                s.borderColorVar = "--line";
                s.borderWidth = 1f;
                s.radius(8f);
                s.shadow(0f, 8f, 28f, 0x73000000);
            }
            case "skeleton" -> {
                s.backgroundVar = "--surface-raised";
                s.radius(4f);
            }
            case "text" -> {
                s.colorVar = "--text";
                s.fontSize(12);
            }
            case "divider" -> {
                s.height(1f).width(Style.Length.percent(100));
                s.backgroundVar = "--line";
            }
            default -> {
                s.colorVar = "--text";
            }
        }
    }

    private static void collectMatches(UiNode node, UssParser.Sheet sheet, int layer,
                                       float viewportWidth, List<MatchedRule> out) {
        for (UssParser.Rule r : sheet.rules()) {
            if (viewportWidth >= r.maxViewportWidth()) continue;
            if (matches(node, r.selector())) {
                out.add(new MatchedRule(layer, r));
            }
        }
    }

    public static boolean matches(UiNode node, UssParser.Selector selector) {
        List<UssParser.SelectorPart> parts = selector.parts();
        int idx = parts.size() - 1;
        if (!matchesSimple(node, parts.get(idx).simple())) return false;
        UiNode cur = node;
        while (idx > 0) {
            boolean direct = parts.get(idx).directChild();
            UssParser.SimpleSelector need = parts.get(idx - 1).simple();
            if (direct) {
                cur = cur.parent;
                if (cur == null || !matchesSimple(cur, need)) return false;
            } else {
                cur = cur.parent;
                while (cur != null && !matchesSimple(cur, need)) {
                    cur = cur.parent;
                }
                if (cur == null) return false;
            }
            idx--;
        }
        return true;
    }

    private static boolean matchesSimple(UiNode node, UssParser.SimpleSelector s) {
        if (s.type() != null && !s.type().equals("*") && !s.type().equals(node.type)) return false;
        if (s.id() != null && !s.id().equals(node.id)) return false;
        for (String cls : s.classes()) {
            if (!node.hasClass(cls)) return false;
        }
        for (String p : s.pseudos()) {
            boolean ok = switch (p) {
                case "hover" -> node.hovered;
                case "pressed" -> node.pressed;
                case "focus" -> node.focused && (node.ring || com.gaodynasty.gdynworld.internal.client.uikit.text.TextEdit.edits(node));
                case "disabled" -> !node.enabled;
                case "checked" -> node.checked;
                default -> false;
            };
            if (!ok) return false;
        }
        return true;
    }
}
