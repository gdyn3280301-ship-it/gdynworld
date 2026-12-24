package com.gaodynasty.gdynworld.internal.client.uikit.input;

import com.gaodynasty.gdynworld.api.render.InlineView;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Cursor;
import com.gaodynasty.gdynworld.api.ui.Curve;
import com.gaodynasty.gdynworld.api.ui.Drag;
import com.gaodynasty.gdynworld.api.ui.Gradient;
import com.gaodynasty.gdynworld.api.ui.Graph;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.Pointer;
import com.gaodynasty.gdynworld.api.ui.UiCommand;
import com.gaodynasty.gdynworld.api.ui.UiEvent;
import com.gaodynasty.gdynworld.internal.client.uikit.render.Batch5Painter;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiAnimator;
import com.gaodynasty.gdynworld.internal.client.uikit.text.ExprEval;
import com.gaodynasty.gdynworld.internal.client.uikit.text.TextEdit;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * 界面输入分发：命中、悬停、按下、焦点、Tab 换焦点、滚动，以及各种控件自己的操作。
 * 传进来的坐标是界面坐标；控件在滚动区里时，先换算到它没滚动时的位置再比。
 */
public final class UiInput {
    public static final float ROW = 22f;
    /** 下拉最多一次露出几行。 */
    public static final int POPUP_ROWS = 10;

    /** 下拉列表画在哪。 */
    public record Popup(float x, float y, float w, float h, int top, int rows) {
        public int at(double mx, double my) {
            if (mx < x || mx > x + w || my < y || my > y + h) return -1;
            return rows <= 0 ? -1 : top + Math.clamp((int) ((my - y - 2) / ROW), 0, rows - 1);
        }
    }

    /** 从端口往外拉、还没接上的线。 */
    public record Wire(Graph.Node node, Graph.Port port, float x, float y) {}

    private UiNode hovered, pressed, focused, openDropdown, scrolling;
    private double startX, startY, startValue;
    private float scrollGrab, panX, panY;
    private boolean moved, selecting;
    private int clicks;
    private long clickAt;
    private double clickX, clickY;
    private Graph.Node graphNode;
    private @Nullable Wire wire;
    private @Nullable UiNode moving;   // 正拖着的窗口
    private float moveX, moveY;
    private float wantX = Float.NaN;   // 上下移动光标时想停在哪一列

    /** 窗口右上角两个按钮的大小。 */
    public static final float BUTTON = 22f;
    private static final int LEFT = 1, RIGHT = 2, TOP = 4, BOTTOM = 8;
    /** 点窗口的叉号做什么。没有就不画按钮，也不能拉大小。 */
    public @Nullable Runnable closer;
    private @Nullable UiNode sizing;
    private int sides;
    private float sizeW, sizeH, sizeX, sizeY;
    private int frameButton = -1;
    private @Nullable UiNode framePressed;

    public boolean framed(UiNode n) { return closer != null && n.type.equals("window") && n.parent != null && n.parent.parent == null; }

    /** 最上面那个窗口的边在不在鼠标下面，外面让出 4 个像素好抓。 */
    private int edge(UiNode root, double mx, double my) {
        for (int i = root.children.size() - 1; i >= 0; i--) {
            UiNode n = root.children.get(i);
            var b = n.box;
            if (mx < b.x - 4 || mx > b.x + b.w + 4 || my < b.y - 4 || my > b.y + b.h + 4) continue;
            if (!framed(n)) return 0;
            boolean corner = Math.min(mx - b.x, b.x + b.w - mx) < 12 && Math.min(my - b.y, b.y + b.h - my) < 12;
            int s = mx < b.x + 4 ? LEFT : mx > b.x + b.w - 4 ? RIGHT : 0;
            s |= my < b.y + 4 ? TOP : my > b.y + b.h - 4 ? BOTTOM : 0;
            if (s != 0 && corner) s = (mx < b.x + b.w / 2 ? LEFT : RIGHT) | (my < b.y + b.h / 2 ? TOP : BOTTOM);
            if (s != 0) sizing = n;
            return s;
        }
        return 0;
    }

    private static Cursor cursor(int sides) {
        return switch (sides) {
            case LEFT, RIGHT -> Cursor.RESIZE_X;
            case TOP, BOTTOM -> Cursor.RESIZE_Y;
            case LEFT | TOP, RIGHT | BOTTOM -> Cursor.RESIZE_DOWN;
            default -> Cursor.RESIZE_UP;
        };
    }

    private int frameButton(UiNode n, double mx, double my) {
        if (n == null || !framed(n) || my < n.box.y + 6 || my >= n.box.y + 6 + BUTTON) return -1;
        int i = (int) Math.floor((n.box.x + n.box.w - 6 - mx) / BUTTON);
        return i == 0 || i == 1 ? i : -1;
    }

    /** 铺满和原来的大小来回切。 */
    private void fill(UiNode n) {
        UiNode root = n.parent;
        if (n.before == null) {
            n.before = new float[]{n.moveX, n.moveY, n.sizeW, n.sizeH};
            n.moveX = n.moveY = 0;
            n.sizeW = root.box.w;
            n.sizeH = root.box.h;
        } else {
            n.moveX = n.before[0];
            n.moveY = n.before[1];
            n.sizeW = n.before[2];
            n.sizeH = n.before[3];
            n.before = null;
        }
        n.markDirty(UiNode.DIRTY_STYLE | UiNode.DIRTY_LAYOUT | UiNode.DIRTY_PAINT);
    }

    /** 拉着的那条边跟鼠标走，对面那条不动。窗口按居中排，所以挪动量要补一半。 */
    private void size(double mx, double my) {
        UiNode n = sizing, root = n.parent;
        float dx = (float) (mx - startX), dy = (float) (my - startY);
        float w = sizeW + ((sides & RIGHT) != 0 ? dx : (sides & LEFT) != 0 ? -dx : 0), h = sizeH + ((sides & BOTTOM) != 0 ? dy : (sides & TOP) != 0 ? -dy : 0);
        w = Math.clamp(w, Math.min(260f, sizeW), Math.max(sizeW, (sides & LEFT) != 0 ? sizeX + sizeW : root.box.w - sizeX));
        h = Math.clamp(h, Math.min(160f, sizeH), Math.max(sizeH, (sides & TOP) != 0 ? sizeY + sizeH : root.box.h - sizeY));
        n.sizeW = w;
        n.sizeH = h;
        n.moveX = moveX + (w - sizeW) / 2 * ((sides & LEFT) != 0 ? -1 : 1);
        n.moveY = moveY + (h - sizeH) / 2 * ((sides & TOP) != 0 ? -1 : 1);
        n.before = null;
        n.markDirty(UiNode.DIRTY_STYLE | UiNode.DIRTY_LAYOUT | UiNode.DIRTY_PAINT);
    }

    public UiNode focused() { return focused; }
    public UiNode hovered() { return hovered; }
    public UiNode openDropdown() { return openDropdown; }

    /** 鼠标下面点了会有反应。世界里的面板靠它分清是点面板还是点后面的东西。 */
    public boolean reacts() {
        if (openDropdown != null) return true;
        for (UiNode n = hovered; n != null; n = n.parent) if (n.enabled && (n.focusable || n.onClick != null || n.onDrag != null || n.pointer != null)) return true;
        return false;
    }
    public @Nullable Wire wire() { return wire; }
    /** 正按着拖滚动条的那个。 */
    public UiNode scrolling() { return scrolling; }

    /** 关闭当前最顶层浮层（如下拉菜单），返回 true 表示已消费 Esc。 */
    public boolean closeTopOverlay() {
        if (openDropdown == null) return false;
        openDropdown.dropdownOpen = false;
        openDropdown.filter = "";
        openDropdown.markDirty(UiNode.DIRTY_PAINT);
        openDropdown = null;
        return true;
    }

    /** 下拉列表现在露着哪几项（打了字只留对得上的）。 */
    public static List<Integer> shown(UiNode drop) {
        var out = new ArrayList<Integer>();
        if (drop.optionLabels != null) for (int i = 0; i < drop.optionLabels.size(); i++) if (drop.filter.isEmpty() || UiCommand.fuzzyScore(drop.filter, drop.optionLabels.get(i)) > 0) out.add(i);
        return out;
    }

    private void pickOption(UiNode drop, int row) {
        var rows = shown(drop);
        drop.dropdownOpen = false;
        drop.filter = "";
        drop.markDirty(UiNode.DIRTY_PAINT);
        openDropdown = null;
        if (row < 0 || row >= rows.size() || drop.onSelectIndex == null) return;
        drop.onSelectIndex.accept(rows.get(row));
        changed(drop);
    }

    public static Popup popup(UiNode drop, float top, float bottom) {
        int n = shown(drop).size();
        float x = drop.box.x - drop.scrolledX(), y = drop.box.y - drop.scrolledY(), w = Math.max(drop.box.w, drop.popupW);
        float below = bottom - (y + drop.box.h + 2), above = y - 2 - top;
        int rows = Math.min(n, POPUP_ROWS);
        boolean up = rows * ROW + 4 > below && above > below;
        rows = Math.clamp((int) (((up ? above : below) - 4) / ROW), Math.min(rows, 2), Math.max(1, rows));
        float h = rows * ROW + 4;
        int first = Math.clamp(drop.popupTop, 0, Math.max(0, n - rows));
        return new Popup(x, up ? y - 2 - h : y + drop.box.h + 2, w, h, first, rows);
    }

    private static Popup popup(UiNode drop) {
        UiNode root = drop;
        while (root.parent != null) root = root.parent;
        return popup(drop, 0, Math.max(root.box.h, drop.box.y + drop.box.h + 2 + ROW * 2));
    }

    public void mouseMove(UiNode root, double mx, double my) {
        autoAt = my;
        UiNode hit = hitTest(root, mx, my, 0f, 0f);
        if (hit != hovered) {
            if (hovered != null) hovered.setHovered(false);
            hovered = hit;
            if (hovered != null && hovered.enabled) hovered.setHovered(true);
        }
    }

    public boolean mouseDown(UiNode root, double mx, double my, int button, int modifiers) {
        if (stopAutoScroll()) return true;
        if (openDropdown != null && button == 0) {
            UiNode drop = openDropdown;
            int row = popup(drop).at(mx, my);
            pickOption(drop, row);
            if (row >= 0) return true;
            if (drop.box.contains(mx + drop.scrolledX(), my + drop.scrolledY())) return true;
        }

        mouseMove(root, mx, my);
        long now = System.currentTimeMillis();
        clicks = button == 0 && now - clickAt < 350 && Math.abs(mx - clickX) + Math.abs(my - clickY) < 4 ? clicks + 1 : 1;
        clickAt = now;
        clickX = startX = mx;
        clickY = startY = my;
        moved = false;
        frameButton = button == 0 ? frameButton(hovered, mx, my) : -1;
        if (frameButton >= 0) {
            framePressed = hovered;
            return true;
        }
        sides = button == 0 ? edge(root, mx, my) : 0;
        if (sides != 0) {
            moveX = sizing.moveX;
            moveY = sizing.moveY;
            sizeX = sizing.box.x;
            sizeY = sizing.box.y;
            sizeW = sizing.box.w;
            sizeH = sizing.box.h;
            return true;
        }

        UiNode bar = button == 0 ? scrollbarAt(hovered, mx, my) : null;
        if (bar != null) {
            scrolling = bar;
            float[] t = thumb(bar);
            double ly = my + bar.scrolledY();
            scrollGrab = ly >= t[0] && ly <= t[0] + t[1] ? (float) ly - t[0] : t[1] / 2;
            dragScroll(my);
            return true;
        }

        if (button == 2 && startAutoScroll(hovered, mx, my)) return true;

        UiNode hit = hovered;
        if (hit == null) {
            commitNumberDraft(focused);
            setFocus(null);
            return false;
        }
        UiNode focusTarget = findFocusable(hit);
        if (focusTarget != focused) commitNumberDraft(focused);
        setFocus(focusTarget);

        double lx = mx + hit.scrolledX(), ly = my + hit.scrolledY();
        if (hit.enabled && hit.pointer != null && button < 2) {
            pointed = hit;
            pointedBy = button;
            pointedMods = modifiers;
            hit.setPressed(true);
            if (pointer(Pointer.Phase.DOWN, mx, my, 0)) {
                pressed = button == 0 ? hit : null;
                return true;
            }
        }
        if (button == 1 && hit.enabled) {
            if (hit.type.equals("curve-editor")) curveDown(hit, lx, ly, true);
            if (hit.type.equals("gradient-editor")) gradientDown(hit, lx, true);
            if (hit.type.equals("graph-view")) graphDown(hit, lx, ly);
        }
        if (button == 0 && hit.enabled) {
            pressed = findClickableOrSelf(hit);
            UiNode top = hit;
            while (top.parent != null && top.parent.parent != null) top = top.parent;
            if (top.parent != null && (top.type.equals("window") || top.type.equals("dialog")) && my < top.box.y + 34 && passive(pressed)) {
                moving = top;
                moveX = top.moveX;
                moveY = top.moveY;
            }
            pressed.setPressed(true);
            switch (hit.type) {
                case "textfield", "textarea", "code-editor" -> {
                    if (TextEdit.edits(hit)) textDown(hit, lx, ly, (modifiers & GLFW.GLFW_MOD_SHIFT) != 0);
                }
                case "colorpicker" -> {
                    hit.activeDragIndex = Batch5Painter.colorPart(hit, lx, ly);
                    colorDrag(hit, lx, ly);
                }
                case "curve-editor" -> curveDown(hit, lx, ly, false);
                case "gradient-editor" -> gradientDown(hit, lx, false);
                case "graph-view" -> graphDown(hit, lx, ly);
                case "timeline" -> updateTimelinePlayhead(hit, lx);
                case "slider" -> updateSliderFromX(hit, lx);
                case "numberfield" -> {
                    startValue = hit.boundNumber != null && hit.boundNumber.peek() != null ? hit.boundNumber.peek() : hit.minVal;
                    if (hit.numberDraft != null) textDown(hit, lx, ly, (modifiers & GLFW.GLFW_MOD_SHIFT) != 0);
                }
                case "dropdown" -> {
                    hit.dropdownOpen = !hit.dropdownOpen;
                    openDropdown = hit.dropdownOpen ? hit : null;
                    hit.popupTop = Math.max(0, hit.selectedIndex - POPUP_ROWS / 2);
                    hit.markDirty(UiNode.DIRTY_PAINT);
                }
                case "segmented", "tabs" -> selectSegmentByX(hit, lx);
                case "collapsible" -> {
                    if (ly <= hit.box.y + 24.0 && hit.boundBool != null) hit.boundBool.set(!Boolean.TRUE.equals(hit.boundBool.peek()));
                }
                default -> {}
            }
        }
        dispatchBubble(hit, UiEvent.mouse(UiEvent.Kind.MOUSE_DOWN, mx, my, button, modifiers));
        return true;
    }

    public boolean mouseDrag(UiNode root, double mx, double my, int button) {
        if (frameButton >= 0) return true;
        if (sides != 0 && button == 0) {
            size(mx, my);
            return true;
        }
        if (scrolling != null) {
            dragScroll(my);
            return true;
        }
        if (pointed != null && button == pointedBy) {
            moved |= Math.hypot(mx - startX, my - startY) > 3;
            return pointer(Pointer.Phase.MOVE, mx, my, 0);
        }
        if (pressed == null || !pressed.enabled || button != 0) return false;
        if (moving != null) {
            if (!moved && Math.hypot(mx - startX, my - startY) < 3) return true;
            moved = true;
            if (moving.before != null) {   // 铺满时一拖就变回原来的大小，跟到鼠标下面
                float at = (float) (startX / Math.max(1, moving.box.w));
                float w = Float.isNaN(moving.before[2]) ? moving.box.w * 0.8f : moving.before[2], h = Float.isNaN(moving.before[3]) ? moving.box.h * 0.8f : moving.before[3];
                moving.sizeW = w;
                moving.sizeH = h;
                moving.before = null;
                moveX = (float) startX - at * w - (moving.parent.box.w - w) / 2;
                moveY = -(moving.parent.box.h - h) / 2;
                moving.markDirty(UiNode.DIRTY_STYLE);
            }
            moving.moveX = moveX + (float) (mx - startX);
            moving.moveY = moveY + (float) (my - startY);
            moving.markDirty(UiNode.DIRTY_LAYOUT);
            return true;
        }
        UiNode p = pressed;
        double lx = mx + p.scrolledX(), ly = my + p.scrolledY();
        boolean first = !moved && Math.hypot(mx - startX, my - startY) > 3;
        moved |= first;
        if (p.onDrag != null) {
            if (first) p.onDrag.accept(drag(Drag.Phase.START, mx, my));
            if (moved) p.onDrag.accept(drag(Drag.Phase.MOVE, mx, my));
            return true;
        }
        switch (p.type) {
            case "slider" -> updateSliderFromX(p, lx);
            case "timeline" -> updateTimelinePlayhead(p, lx);
            case "colorpicker" -> colorDrag(p, lx, ly);
            case "textfield", "textarea", "code-editor" -> {
                if (!selecting) return false;
                var edit = TextEdit.of(p);
                p.caretPos = edit.at((float) lx - p.box.x, (float) ly - p.box.y);
                edit.reveal(p.caretPos);
                p.markDirty(UiNode.DIRTY_PAINT);
            }
            case "entity-preview" -> {
                if (p.previewYaw != null) p.previewYaw.set(value(p.previewYaw.peek()) + (float) (mx - startX) * 0.8f);
                if (p.previewPitch != null) p.previewPitch.set(Math.clamp(value(p.previewPitch.peek()) + (float) (my - startY) * 0.6f, -60f, 60f));
                startX = mx;
                startY = my;
                p.markDirty(UiNode.DIRTY_PAINT);
            }
            case "curve-editor" -> {
                if (p.activeDragIndex < 0 || p.boundCurve == null) return false;
                float pad = 8f;
                float t = Math.clamp((float) ((lx - p.box.x - pad) / Math.max(1f, p.box.w - pad * 2f)), 0f, 1f);
                float v = Math.clamp(1f - (float) ((ly - p.box.y - pad) / Math.max(1f, p.box.h - pad * 2f)), 0f, 1f);
                p.boundCurve.set(p.boundCurve.peek().withMoved(p.activeDragIndex, t, v));
            }
            case "gradient-editor" -> {
                if (p.activeDragIndex < 0 || p.boundGradient == null) return false;
                var stops = new ArrayList<>(p.boundGradient.peek().stops());
                var s = stops.get(p.activeDragIndex);
                float low = p.activeDragIndex == 0 ? 0f : stops.get(p.activeDragIndex - 1).t(), high = p.activeDragIndex == stops.size() - 1 ? 1f : stops.get(p.activeDragIndex + 1).t();
                stops.set(p.activeDragIndex, new Gradient.Stop(Math.clamp(gradientT(p, lx), low, high), s.argb()));
                p.boundGradient.set(new Gradient(stops));
            }
            case "graph-view" -> {
                if (p.graphModel == null) return false;
                Graph g = p.graphModel;
                if (wire != null) wire = new Wire(wire.node, wire.port, g.toGraphX((float) lx, p.box.x), g.toGraphY((float) ly, p.box.y));
                else if (graphNode != null) {
                    graphNode.x += (float) ((mx - startX) / g.zoom);
                    graphNode.y += (float) ((my - startY) / g.zoom);
                    startX = mx;
                    startY = my;
                } else {
                    g.panX = panX + (float) (mx - startX);
                    g.panY = panY + (float) (my - startY);
                }
                p.markDirty(UiNode.DIRTY_PAINT);
            }
            case "numberfield" -> {
                if (p.numberDraft != null) {
                    if (!selecting) return false;
                    p.caretPos = TextEdit.of(p).at((float) lx - p.box.x, 0);
                    return true;
                }
                if (!moved || p.boundNumber == null) return false;
                double step = p.stepVal > 0 ? p.stepVal : Math.max(0.01, (p.maxVal - p.minVal) / 200.0);
                p.boundNumber.set(snapAndClamp(startValue + (mx - startX) * step * 0.5, p.minVal, p.maxVal, p.stepVal));
                changed(p);
                p.markDirty(UiNode.DIRTY_PAINT);
            }
            default -> { return false; }
        }
        return true;
    }

    /** 正按着的自绘控件。 */
    private @Nullable UiNode pointed;
    private int pointedBy, pointedMods;

    private boolean pointer(Pointer.Phase phase, double mx, double my, float wheel) {
        UiNode n = pointed;
        n.markDirty(UiNode.DIRTY_PAINT);
        return n.pointer != null && n.pointer.test(new Pointer(phase, (float) (mx + n.scrolledX() - n.box.x), (float) (my + n.scrolledY() - n.box.y), n.box.w, n.box.h, pointedBy, pointedMods, wheel));
    }

    private static float value(Float f) { return f == null ? 0f : f; }

    private Drag drag(Drag.Phase phase, double mx, double my) {
        UiNode root = pressed;
        while (root.parent != null) root = root.parent;
        UiNode under = hitTest(root, mx, my, 0f, 0f);
        while (under != null && under.tag == null) under = under.parent;
        return new Drag(phase, (float) mx, (float) my, (float) startX, (float) startY, area(pressed.parent == null ? pressed : pressed.parent), under == null ? null : under.tag, under == null ? null : area(under));
    }

    private static Drag.Area area(UiNode n) { return new Drag.Area(n.box.x - n.scrolledX(), n.box.y - n.scrolledY(), n.box.w, n.box.h); }

    /** 按着它不会有别的事，可以当标题栏拖。 */
    private static boolean passive(UiNode n) {
        if (n.onClick != null || n.onDrag != null) return false;
        return switch (n.type) {
            case "window", "dialog", "row", "column", "box", "text", "icon", "spacer", "divider", "stack" -> true;
            default -> false;
        };
    }

    private static void changed(UiNode n) { dispatchBubble(n, new UiEvent(UiEvent.Kind.CHANGE, 0, 0, 0, 0, 0, (char) 0, 0, 0)); }

    public boolean mouseUp(UiNode root, double mx, double my, int button, int modifiers) {
        if (scrolling != null) {
            scrolling = null;
            return true;
        }
        mouseMove(root, mx, my);
        if (sides != 0 && button == 0) {
            sides = 0;
            return true;
        }
        if (frameButton >= 0 && button == 0) {
            boolean same = hovered == framePressed && frameButton(hovered, mx, my) == frameButton;
            int which = frameButton;
            frameButton = -1;
            framePressed = null;
            if (same && which == 0) closer.run();
            else if (same) fill(hovered);
            return true;
        }
        if (pointed != null && button == pointedBy) {
            pointed.setPressed(false);
            pointer(Pointer.Phase.UP, mx, my, 0);
            pointed = null;
        }
        UiNode prev = pressed;
        selecting = false;
        if (prev != null && button == 0) {
            prev.setPressed(false);
            var end = prev.onDrag != null && moved ? drag(Drag.Phase.END, mx, my) : null;
            pressed = null;
            if (moving != null) {
                UiNode bar = moving;
                moving = null;
                if (moved) return true;
                if (clicks == 2 && framed(bar)) {
                    fill(bar);
                    return true;
                }
            }
            if (prev.type.equals("graph-view")) graphUp(prev, mx + prev.scrolledX(), my + prev.scrolledY());
            if (end != null) {
                prev.onDrag.accept(end);
                return true;
            }
            if (prev.enabled && isAncestorOrSelf(prev, hovered)) {
                // 数字框：没拖就是要打字
                if (prev.type.equals("numberfield") && prev.boundNumber != null && !moved && prev.numberDraft == null) {
                    prev.numberDraft = prev.text;
                    prev.selectionStart = 0;
                    prev.caretPos = prev.text.length();
                }
                UiNode text = hovered;
                if (!moved && text.inline != null && InlineView.click(text.inline, (float) (mx + text.scrolledX() - text.box.x - text.inlineX), (float) (my + text.scrolledY() - text.box.y - text.inlineY), tag -> {
                    for (UiNode n = text; n != null; n = n.parent) if (n.onTag != null && n.onTag.test(tag)) return true;
                    return false;
                })) return true;
                dispatchBubble(prev, UiEvent.mouse(UiEvent.Kind.CLICK, mx, my, button, modifiers));
                if (("toggle".equals(prev.type) || "checkbox".equals(prev.type)) && prev.boundBool != null) {
                    prev.boundBool.set(!Boolean.TRUE.equals(prev.boundBool.peek()));
                    changed(prev);
                }
                else if (prev.onClick != null) prev.onClick.run();
                if (clicks == 2 && !moved) for (UiNode n = hovered; n != null; n = n.parent) if (n.onDoubleClick != null) {
                    n.onDoubleClick.run();
                    break;
                }
            }
        }
        if (hovered != null) {
            dispatchBubble(hovered, UiEvent.mouse(UiEvent.Kind.MOUSE_UP, mx, my, button, modifiers));
            return true;
        }
        return prev != null;
    }

    public boolean mouseScrolled(UiNode root, double mx, double my, double dx, double dy, int modifiers) {
        if (openDropdown != null) {
            var p = popup(openDropdown);
            if (p.at(mx, my) >= 0) {
                openDropdown.popupTop = Math.clamp(p.top - (int) Math.signum(dy) * 2, 0, Math.max(0, shown(openDropdown).size() - p.rows));
                return true;
            }
            closeTopOverlay();
        }
        UiNode hit = hitTest(root, mx, my, 0f, 0f);
        if (hit == null) return false;
        if (hit.pointer != null && hit.enabled) {
            UiNode was = pointed;
            int by = pointedBy, mods = pointedMods;
            pointed = hit;
            pointedBy = -1;
            pointedMods = modifiers;
            boolean used = pointer(Pointer.Phase.WHEEL, mx, my, (float) dy);
            pointed = was;
            pointedBy = by;
            pointedMods = mods;
            if (used) return true;
        }
        if ("graph-view".equals(hit.type) && hit.graphModel != null) {
            Graph g = hit.graphModel;
            if (dx != 0 && Math.abs(dx) > Math.abs(dy)) {   // 触控板横着划
                g.panX += (float) dx * 24f;
                hit.markDirty(UiNode.DIRTY_PAINT);
                return true;
            }
            float lx = (float) (mx + hit.scrolledX()) - hit.box.x, ly = (float) (my + hit.scrolledY()) - hit.box.y;
            float gx = (lx - g.panX) / g.zoom, gy = (ly - g.panY) / g.zoom;
            g.setZoom(g.zoom * (dy > 0 ? 1.12f : 1 / 1.12f));
            g.panX = lx - gx * g.zoom;   // 鼠标指着的地方不动
            g.panY = ly - gy * g.zoom;
            hit.markDirty(UiNode.DIRTY_PAINT);
            return true;
        }
        if ("entity-preview".equals(hit.type) && hit.previewZoom != null) {
            float cur = hit.previewZoom.peek() == null ? 1f : hit.previewZoom.peek();
            hit.previewZoom.set(Math.clamp(cur * (dy > 0 ? 1.1f : 0.9f), 0.4f, 3.0f));
            hit.markDirty(UiNode.DIRTY_PAINT);
            return true;
        }
        for (UiNode cur = hit; cur != null; cur = cur.parent) {
            if (!scrollable(cur)) continue;
            float side = (float) (dx != 0 ? dx : (modifiers & GLFW.GLFW_MOD_SHIFT) != 0 ? dy : 0);
            if (side != 0 && cur.box.contentW > cur.box.w + 1) {
                cur.scrollX = Math.clamp(cur.scrollX - side * 24f, 0f, cur.box.contentW - cur.box.w);
                cur.markDirty(UiNode.DIRTY_PAINT);
                return true;
            }
            float from = Float.isNaN(cur.scrollGoal) ? cur.scrollY : cur.scrollGoal, to = Math.clamp(from - (float) dy * 32f, 0f, cur.maxScrollY());
            if (Math.abs(to - from) < 0.01f) continue;
            glideTo(cur, to);
            return true;
        }
        return false;
    }

    /** 滚轮滚动要不要带过渡；界面每帧调 {@link #glide} 时才打开。 */
    public boolean smooth;
    private final List<UiNode> gliding = new ArrayList<>();

    /** 键盘换了选中的行，下一帧把它滚进来。 */
    private @Nullable UiNode reveal;

    private static @Nullable UiNode selected(UiNode n) {
        for (UiNode c : n.children) if (c.hasClass("selected")) return c;
        return null;
    }

    public void glide(float seconds) {
        if (reveal != null) {
            UiNode n = reveal, row = selected(n);
            reveal = null;
            if (row != null && !n.disposed) {
                float top = row.box.y - n.box.y;
                if (top < n.scrollY) glideTo(n, top - 4);
                else if (top + row.box.h > n.scrollY + n.box.h) glideTo(n, top + row.box.h - n.box.h + 4);
            }
        }
        if (auto != null) {
            double off = autoAt - autoY;
            if (auto.disposed) auto = null;
            else if (Math.abs(off) > 6) scrollTo(auto, auto.scrollY + (float) (off - Math.signum(off) * 6) * seconds * 10f);
        }
        for (var it = gliding.iterator(); it.hasNext(); ) {
            UiNode n = it.next();
            float goal = Float.isNaN(n.scrollGoal) ? n.scrollY : Math.min(n.scrollGoal, n.maxScrollY());
            float next = n.scrollY + (goal - n.scrollY) * (1f - (float) Math.exp(-seconds * 20f));
            boolean done = n.disposed || Math.abs(goal - next) < 0.3f;
            if (!n.disposed) scrollTo(n, done ? goal : next);
            if (done) {
                n.scrollGoal = Float.NaN;
                it.remove();
            } else n.scrollGoal = goal;
        }
    }

    private static boolean scrollable(UiNode n) {
        Style s = n.computedStyle != null ? n.computedStyle : n.inlineStyle;
        return s.effOverflow() == Style.Overflow.SCROLL && (n.maxScrollY() > 0f || n.box.contentW > n.box.w + 1 && n.type.equals("code-editor"));
    }

    private static void scrollTo(UiNode n, float y) {
        n.scrollY = y;
        n.clampScroll();
        if ("list".equals(n.type) && n.virtualItems != null) {
            Build.rebuildVirtualList(n);
            n.markDirty(UiNode.DIRTY_LAYOUT | UiNode.DIRTY_STYLE | UiNode.DIRTY_PAINT);
        } else n.markDirty(UiNode.DIRTY_PAINT);
    }

    // ---- 中键自动滚屏 ----

    private @Nullable UiNode auto;
    private double autoX, autoY, autoAt;

    /** 按下中键的地方，没在自动滚屏是 null。 */
    public double @Nullable [] autoScroll() { return auto == null ? null : new double[]{autoX, autoY}; }

    public boolean stopAutoScroll() {
        boolean was = auto != null;
        auto = null;
        return was;
    }

    private boolean startAutoScroll(@Nullable UiNode from, double mx, double my) {
        for (UiNode n = from; n != null; n = n.parent) {
            if (!scrollable(n) || n.maxScrollY() <= 0f) continue;
            auto = n;
            autoX = mx;
            autoY = autoAt = my;
            return true;
        }
        return false;
    }

    /** 整页翻、回顶、到底：从焦点（没有就从鼠标下面）往外找能滚的。 */
    private boolean pageKey(int key) {
        int way = switch (key) {
            case GLFW.GLFW_KEY_PAGE_UP -> -1;
            case GLFW.GLFW_KEY_PAGE_DOWN -> 1;
            case GLFW.GLFW_KEY_HOME -> -2;
            case GLFW.GLFW_KEY_END -> 2;
            default -> 0;
        };
        if (way == 0) return false;
        for (UiNode start : new UiNode[]{focused, hovered}) {
            for (UiNode n = start; n != null; n = n.parent) {
                if (!scrollable(n) || n.maxScrollY() <= 0f) continue;
                float from = Float.isNaN(n.scrollGoal) ? n.scrollY : n.scrollGoal;
                glideTo(n, way == -2 ? 0f : way == 2 ? n.maxScrollY() : from + way * (n.box.h - 24f));
                return true;
            }
        }
        return false;
    }

    private void glideTo(UiNode n, float to) {
        to = Math.clamp(to, 0f, n.maxScrollY());
        if (!smooth || UiAnimator.isReducedMotion()) {
            scrollTo(n, to);
            return;
        }
        n.scrollGoal = to;
        if (!gliding.contains(n)) gliding.add(n);
    }

    /** 鼠标停在这里该是什么样。 */
    public Cursor cursor(double mx, double my) {
        if (scrolling != null || frameButton >= 0) return Cursor.ARROW;
        if (sides != 0) return cursor(sides);
        if (pressed == null && hovered != null) {
            UiNode root = hovered;
            while (root.parent != null) root = root.parent;
            int s = edge(root, mx, my);
            if (s != 0) return cursor(s);
            if (frameButton(hovered, mx, my) >= 0) return Cursor.HAND;
        }
        if (moving != null && moved) return Cursor.MOVE;
        if (auto != null) return Cursor.RESIZE_Y;
        if (pressed == null && scrollbarAt(hovered, mx, my) != null) return Cursor.ARROW;
        for (UiNode n = pressed != null ? pressed : hovered; n != null; n = n.parent) {
            if (!n.enabled) return Cursor.NO;
            if (n.cursor != null) return n.cursor;
            if (n.inline != null && pressed == null && InlineView.hot(n.inline, (float) (mx + n.scrolledX() - n.box.x - n.inlineX), (float) (my + n.scrolledY() - n.box.y - n.inlineY))) return Cursor.HAND;
            switch (n.type) {
                case "textfield", "textarea", "code-editor" -> { return Cursor.TEXT; }
                case "numberfield" -> { return n.numberDraft != null ? Cursor.TEXT : Cursor.RESIZE_X; }
                case "colorpicker", "curve-editor" -> { return Cursor.CROSS; }
                case "graph-view", "entity-preview" -> { return pressed == n && wire == null ? Cursor.MOVE : Cursor.ARROW; }
                case "button", "toggle", "checkbox", "radio", "dropdown", "segmented", "tabs", "slider" -> { return Cursor.HAND; }
                default -> {}
            }
            if (n.onClick != null) return Cursor.HAND;
        }
        return Cursor.ARROW;
    }

    /** 右键点在能打字的地方时，剪切复制这些能用的键；不是就返回 null。 */
    public @Nullable UiNode editable() { return focused != null && focused.enabled && TextEdit.edits(focused) ? focused : null; }

    /** 滑块的上边（没滚动的坐标）和高。 */
    public static float[] thumb(UiNode n) {
        float track = n.box.h - 4f, h = Math.max(18f, track * Math.min(1f, n.box.h / Math.max(1f, n.box.contentH)));
        return new float[]{n.box.y + 2f + (track - h) * (n.scrollY / Math.max(1e-3f, n.maxScrollY())), h};
    }

    private static @Nullable UiNode scrollbarAt(@Nullable UiNode from, double mx, double my) {
        for (UiNode n = from; n != null; n = n.parent) {
            if (!scrollable(n) || n.maxScrollY() <= 0f || n.box.h <= 24f) continue;
            double lx = mx + n.scrolledX(), ly = my + n.scrolledY();
            if (lx >= n.box.x + n.box.w - 7f && lx <= n.box.x + n.box.w && ly >= n.box.y && ly <= n.box.y + n.box.h) return n;
        }
        return null;
    }

    private void dragScroll(double my) {
        UiNode n = scrolling;
        float h = thumb(n)[1], room = n.box.h - 4f - h;
        n.scrollGoal = Float.NaN;
        scrollTo(n, ((float) (my + n.scrolledY()) - scrollGrab - n.box.y - 2f) / Math.max(1f, room) * n.maxScrollY());
    }

    // ---- 键盘 ----

    public boolean keyDown(UiNode root, int keyCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_TAB && !(focused != null && focused.type.equals("code-editor") && modifiers == 0)) {
            commitNumberDraft(focused);
            cycleFocus(root, (modifiers & GLFW.GLFW_MOD_SHIFT) != 0);
            return true;
        }
        if (openDropdown != null) {
            var drop = openDropdown;
            int n = shown(drop).size();
            switch (keyCode) {
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                    pickOption(drop, drop.filter.isEmpty() ? shown(drop).indexOf(drop.selectedIndex) : 0);
                    return true;
                }
                case GLFW.GLFW_KEY_BACKSPACE -> {
                    if (!drop.filter.isEmpty()) drop.filter = drop.filter.substring(0, drop.filter.length() - 1);
                    return true;
                }
                default -> {}
            }
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && (stopAutoScroll() || closeTopOverlay())) return true;
        if (focused == null || !focused.enabled) return pageKey(keyCode);
        UiEvent ev = UiEvent.key(keyCode, modifiers);
        dispatchBubble(focused, ev);
        if (ev.defaultPrevented()) {
            if (focused.hasClass("tree")) reveal = focused;
            return true;
        }
        if (editable() == null && pageKey(keyCode)) return true;
        boolean press = keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_SPACE;
        switch (focused.type) {
            case "button", "radio" -> {
                if (!press) return false;
                if (focused.onClick != null) focused.onClick.run();
                return true;
            }
            case "toggle", "checkbox", "collapsible" -> {
                if (!press || focused.boundBool == null) return false;
                focused.boundBool.set(!Boolean.TRUE.equals(focused.boundBool.peek()));
                changed(focused);
                return true;
            }
            case "segmented", "tabs", "dropdown" -> {
                int step = keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_UP ? -1 : keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_DOWN ? 1 : 0;
                if (step == 0 || focused.optionLabels == null || focused.optionLabels.isEmpty() || focused.onSelectIndex == null) return false;
                focused.onSelectIndex.accept(Math.clamp(focused.selectedIndex + step, 0, focused.optionLabels.size() - 1));
                changed(focused);
                return true;
            }
            case "slider" -> {
                if (focused.boundNumber == null || keyCode != GLFW.GLFW_KEY_LEFT && keyCode != GLFW.GLFW_KEY_RIGHT) return false;
                double cur = focused.boundNumber.peek() == null ? focused.minVal : focused.boundNumber.peek();
                double step = focused.stepVal > 0 ? focused.stepVal : (focused.maxVal - focused.minVal) / 20.0;
                focused.boundNumber.set(snapAndClamp(cur + (keyCode == GLFW.GLFW_KEY_RIGHT ? step : -step), focused.minVal, focused.maxVal, focused.stepVal));
                changed(focused);
                return true;
            }
            case "numberfield" -> {
                if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                    commitNumberDraft(focused);
                    return true;
                }
                if (keyCode == GLFW.GLFW_KEY_ESCAPE && focused.numberDraft != null) {
                    focused.numberDraft = null;
                    focused.markDirty(UiNode.DIRTY_PAINT);
                    return true;
                }
                return TextEdit.edits(focused) && textKey(focused, keyCode, modifiers);
            }
            default -> { return TextEdit.edits(focused) && textKey(focused, keyCode, modifiers); }
        }
    }

    /** 正在打字的控件自己有没有可撤销的，有就先撤它的。 */
    public boolean textUndo() { return focused != null && TextEdit.edits(focused) && (!focused.undo.isEmpty() || !focused.redo.isEmpty()); }

    /** 焦点在录快捷键的控件上，界面自己的快捷键先让开。 */
    public boolean grabsKeys() { return focused != null && focused.hasClass("grab-keys"); }

    public boolean charTyped(char ch, int modifiers) {
        if (openDropdown != null && ch >= 32 && ch != 127) {
            openDropdown.filter += ch;
            openDropdown.popupTop = 0;
            openDropdown.markDirty(UiNode.DIRTY_PAINT);
            return true;
        }
        if (focused == null || !focused.enabled || ch < 32 || ch == 127 || !TextEdit.edits(focused)) return false;
        if (focused.type.equals("numberfield") && "0123456789.+-*/() ".indexOf(ch) < 0) return false;
        if (focused.numberDraft == null && focused.type.equals("numberfield")) {   // 用键盘移过来直接打字，整个换掉
            focused.numberDraft = focused.text;
            focused.selectionStart = 0;
            focused.caretPos = focused.text.length();
        }
        insert(focused, String.valueOf(ch), true);
        return true;
    }

    private void textDown(UiNode n, double lx, double ly, boolean extend) {
        var edit = TextEdit.of(n);
        int at = edit.at((float) lx - n.box.x, (float) ly - n.box.y);
        selecting = clicks == 1;
        if (clicks == 2) {
            n.selectionStart = word(edit.text, at, -1);
            n.caretPos = word(edit.text, at, 1);
        } else if (clicks >= 3) {
            var l = edit.lines.get(edit.row(at));
            n.selectionStart = l.from();
            n.caretPos = l.to();
        } else {
            n.caretPos = at;
            if (!extend) n.selectionStart = at;
        }
        wantX = Float.NaN;
        n.markDirty(UiNode.DIRTY_PAINT);
    }

    /** 这个位置往前或往后到词的边上。 */
    private static int word(String s, int at, int way) {
        int i = at;
        if (way < 0) {
            while (i > 0 && !Character.isLetterOrDigit(s.charAt(i - 1)) && s.charAt(i - 1) != '\n') i--;
            while (i > 0 && Character.isLetterOrDigit(s.charAt(i - 1))) i--;
        } else {
            while (i < s.length() && Character.isLetterOrDigit(s.charAt(i))) i++;
            if (i == at) while (i < s.length() && !Character.isLetterOrDigit(s.charAt(i)) && s.charAt(i) != '\n') i++;
        }
        return i == at ? Math.clamp(at + way, 0, s.length()) : i;
    }

    private static void write(UiNode n, String text) {
        if (n.type.equals("numberfield")) n.numberDraft = text;
        else n.boundText.set(text);
    }

    /** 用这段字换掉选中的（没选就插进去）。 */
    private void insert(UiNode n, String add, boolean typing) {
        String cur = TextEdit.value(n);
        int a = Math.clamp(n.caretPos, 0, cur.length()), b = Math.clamp(n.selectionStart, 0, cur.length()), from = Math.min(a, b), to = Math.max(a, b);
        long now = System.currentTimeMillis();
        if (!typing || n.undo.isEmpty() || now - n.undoAt > 700) {
            n.undo.addLast(new Object[]{cur, a});
            if (n.undo.size() > 100) n.undo.pollFirst();
        }
        n.undoAt = typing ? now : 0;
        n.redo.clear();
        write(n, cur.substring(0, from) + add + cur.substring(to));
        n.caretPos = n.selectionStart = from + add.length();
        wantX = Float.NaN;
        touched(n);
    }

    private void touched(UiNode n) {
        if (n.box.w > 0) TextEdit.of(n).reveal(n.caretPos);
        n.markDirty(UiNode.DIRTY_PAINT);
        dispatchBubble(n, new UiEvent(UiEvent.Kind.CHANGE, 0, 0, 0, 0, 0, (char) 0, 0, 0));
    }

    private boolean textKey(UiNode n, int key, int modifiers) {
        String cur = TextEdit.value(n);
        int pos = Math.clamp(n.caretPos, 0, cur.length()), other = Math.clamp(n.selectionStart, 0, cur.length());
        boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0, shift = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
        if (ctrl) {
            switch (key) {
                case GLFW.GLFW_KEY_A -> {
                    n.selectionStart = 0;
                    n.caretPos = cur.length();
                    n.markDirty(UiNode.DIRTY_PAINT);
                    return true;
                }
                case GLFW.GLFW_KEY_C, GLFW.GLFW_KEY_X -> {
                    if (pos != other) {
                        clipboard(cur.substring(Math.min(pos, other), Math.max(pos, other)));
                        if (key == GLFW.GLFW_KEY_X) insert(n, "", false);
                    }
                    return true;
                }
                case GLFW.GLFW_KEY_V -> {
                    String clip = clipboard().replace("\r", "");
                    if (!n.multiline) clip = clip.replace("\n", " ");
                    if (!clip.isEmpty()) insert(n, clip, false);
                    return true;
                }
                case GLFW.GLFW_KEY_Z, GLFW.GLFW_KEY_Y -> {
                    boolean back = key == GLFW.GLFW_KEY_Z && !shift;
                    var from = back ? n.undo : n.redo;
                    var old = from.pollLast();
                    if (old == null) return true;
                    (back ? n.redo : n.undo).addLast(new Object[]{cur, pos});
                    n.undoAt = 0;
                    write(n, (String) old[0]);
                    n.caretPos = n.selectionStart = (int) old[1];
                    touched(n);
                    return true;
                }
            }
        }
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            if (!n.multiline) return false;
            String indent = "";
            if (n.type.equals("code-editor")) {
                int line = cur.lastIndexOf('\n', pos - 1) + 1, end = line;
                while (end < pos && cur.charAt(end) == ' ') end++;
                indent = cur.substring(line, end) + (pos > 0 && cur.charAt(pos - 1) == '{' ? "    " : "");
            }
            insert(n, "\n" + indent, false);
            return true;
        }
        if (key == GLFW.GLFW_KEY_TAB) {
            insert(n, "    ", false);
            return true;
        }
        if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) {
            boolean back = key == GLFW.GLFW_KEY_BACKSPACE;
            if (pos == other) {
                if (back ? pos == 0 : pos == cur.length()) return true;
                n.selectionStart = ctrl ? word(cur, pos, back ? -1 : 1) : cur.offsetByCodePoints(pos, back ? -1 : 1);
            }
            insert(n, "", true);
            return true;
        }
        var edit = TextEdit.of(n);
        int row = edit.row(pos), to;
        float want = Float.NaN;
        switch (key) {
            case GLFW.GLFW_KEY_LEFT -> to = !shift && !ctrl && pos != other ? Math.min(pos, other) : pos == 0 ? 0 : ctrl ? word(cur, pos, -1) : cur.offsetByCodePoints(pos, -1);
            case GLFW.GLFW_KEY_RIGHT -> to = !shift && !ctrl && pos != other ? Math.max(pos, other) : pos == cur.length() ? pos : ctrl ? word(cur, pos, 1) : cur.offsetByCodePoints(pos, 1);
            case GLFW.GLFW_KEY_HOME -> to = ctrl ? 0 : edit.lines.get(row).from();
            case GLFW.GLFW_KEY_END -> to = ctrl ? cur.length() : edit.lines.get(row).to();
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_PAGE_UP, GLFW.GLFW_KEY_PAGE_DOWN -> {
                if (!n.multiline) return false;
                int page = key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN ? 1 : Math.max(1, (int) (n.box.h / edit.line) - 1);
                int next = row + (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_PAGE_UP ? -page : page);
                want = Float.isNaN(wantX) ? edit.x(pos) : wantX;
                to = next < 0 ? 0 : next >= edit.lines.size() ? cur.length() : edit.near(next, want);
            }
            default -> { return false; }
        }
        wantX = want;
        n.caretPos = to;
        if (!shift) n.selectionStart = to;
        n.undoAt = 0;
        edit.reveal(to);
        n.markDirty(UiNode.DIRTY_PAINT);
        return true;
    }

    private void commitNumberDraft(UiNode field) {
        if (field == null || !"numberfield".equals(field.type) || field.numberDraft == null || field.boundNumber == null) return;
        double val = ExprEval.eval(field.numberDraft);
        field.numberDraft = null;
        field.undo.clear();
        field.redo.clear();
        if (!Double.isNaN(val)) {
            field.boundNumber.set(snapAndClamp(val, field.minVal, field.maxVal, field.stepVal));
            dispatchBubble(field, new UiEvent(UiEvent.Kind.CHANGE, 0, 0, 0, 0, 0, (char) 0, 0, 0));
        }
        field.markDirty(UiNode.DIRTY_PAINT);
    }

    private static String clipboard() {
        Minecraft mc = Minecraft.getInstance();
        return mc == null ? "" : mc.keyboardHandler.getClipboard();
    }

    private static void clipboard(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) mc.keyboardHandler.setClipboard(text);
    }

    // ---- 控件 ----

    private void updateSliderFromX(UiNode slider, double lx) {
        if (slider.boundNumber == null || slider.box.w <= 1f) return;
        double ratio = Math.clamp((lx - slider.box.x) / slider.box.w, 0.0, 1.0);
        slider.boundNumber.set(snapAndClamp(slider.minVal + ratio * (slider.maxVal - slider.minVal), slider.minVal, slider.maxVal, slider.stepVal));
        slider.markDirty(UiNode.DIRTY_PAINT);
    }

    private static double snapAndClamp(double v, double min, double max, double step) {
        if (step > 0.0) v = min + Math.round((v - min) / step) * step;
        return Math.max(min, Math.min(max, v));
    }

    private void selectSegmentByX(UiNode node, double lx) {
        if (node.optionLabels == null || node.optionLabels.isEmpty() || node.onSelectIndex == null || node.box.w <= 0f) return;
        node.onSelectIndex.accept(Math.clamp((int) Math.floor((lx - node.box.x) / (node.box.w / node.optionLabels.size())), 0, node.optionLabels.size() - 1));
    }

    private void colorDrag(UiNode node, double lx, double ly) {
        if (node.boundColor == null || node.activeDragIndex < 0) return;
        int cur = node.boundColor.peek() == null ? 0xFF6C9EF8 : node.boundColor.peek();
        node.boundColor.set(Batch5Painter.colorAt(node, lx, ly, cur));
    }

    private void curveDown(UiNode node, double lx, double ly, boolean remove) {
        node.activeDragIndex = -1;
        if (node.boundCurve == null || node.boundCurve.peek() == null) return;
        float pad = 8f, cw = Math.max(1f, node.box.w - pad * 2f), ch = Math.max(1f, node.box.h - pad * 2f);
        float t = Math.clamp((float) ((lx - node.box.x - pad) / cw), 0f, 1f), v = Math.clamp(1f - (float) ((ly - node.box.y - pad) / ch), 0f, 1f);
        Curve c = node.boundCurve.peek();
        int nearest = -1;
        float best = 10f;
        List<Curve.Point> pts = c.points();
        for (int i = 0; i < pts.size(); i++) {
            float d = (float) Math.hypot(lx - (node.box.x + pad + pts.get(i).t() * cw), ly - (node.box.y + pad + (1f - pts.get(i).v()) * ch));
            if (d < best) {
                best = d;
                nearest = i;
            }
        }
        if (remove) {
            if (nearest > 0 && nearest < pts.size() - 1) node.boundCurve.set(c.withRemoved(nearest));
            return;
        }
        if (nearest < 0) {   // 加完接着拖
            Curve more = c.withAdded(t, v);
            node.boundCurve.set(more);
            for (int i = 0; i < more.points().size(); i++) if (Math.abs(more.points().get(i).t() - t) < 1e-4f) nearest = i;
        }
        node.activeDragIndex = nearest;
    }

    private static float gradientT(UiNode n, double lx) { return Math.clamp((float) ((lx - n.box.x - 6f) / Math.max(10f, n.box.w - 12f)), 0f, 1f); }

    private void gradientDown(UiNode node, double lx, boolean remove) {
        node.activeDragIndex = -1;
        if (node.boundGradient == null || node.boundGradient.peek() == null) return;
        var stops = new ArrayList<>(node.boundGradient.peek().stops());
        float t = gradientT(node, lx), near = 6f / Math.max(10f, node.box.w - 12f);
        int hit = -1;
        for (int i = 0; i < stops.size(); i++) if (Math.abs(stops.get(i).t() - t) < near) hit = i;
        if (remove) {
            if (hit >= 0 && stops.size() > 2) {
                stops.remove(hit);
                node.boundGradient.set(new Gradient(stops));
            }
            return;
        }
        if (hit < 0) {
            hit = 0;
            while (hit < stops.size() && stops.get(hit).t() < t) hit++;
            stops.add(hit, new Gradient.Stop(t, node.boundGradient.peek().sample(t)));
            node.boundGradient.set(new Gradient(stops));
        }
        node.activeDragIndex = hit;
    }

    private void graphDown(UiNode node, double lx, double ly) {
        Graph g = node.graphModel;
        if (g == null) return;
        panX = g.panX;
        panY = g.panY;
        graphNode = null;
        wire = null;
        float gx = g.toGraphX((float) lx, node.box.x), gy = g.toGraphY((float) ly, node.box.y);
        if (g.onConnect != null) {
            var port = g.portAt(gx, gy, 8f / Math.min(1f, g.zoom));
            if (port != null) {
                if (port.port().input()) {   // 从接好的入口往外拽，就是把那根线拔下来
                    for (Graph.Edge e : g.edges()) {
                        if (!e.toNode().equals(port.node().id) || !e.toPort().equals(port.port().id())) continue;
                        g.disconnect(e);
                        var from = g.node(e.fromNode());
                        for (Graph.Port o : from.outputs) if (o.id().equals(e.fromPort())) port = new Graph.Hit(from, o);
                        break;
                    }
                }
                wire = new Wire(port.node(), port.port(), gx, gy);
                return;
            }
        }
        List<Graph.Node> list = g.nodes();
        for (int i = list.size() - 1; i >= 0; i--) {
            Graph.Node n = list.get(i);
            if (gx < n.x || gx > n.x + n.width || gy < n.y || gy > n.y + n.height) continue;
            if (!g.down) graphNode = n;   // 树的位置是排好的，按着节点拖也是挪整张图
            if (node.graphSelectedId != null) node.graphSelectedId.set(n.id);
            return;
        }
        if (node.graphSelectedId != null) node.graphSelectedId.set(null);
    }

    private void graphUp(UiNode node, double lx, double ly) {
        graphNode = null;
        if (wire == null) return;
        Graph g = node.graphModel;
        var end = g.portAt(g.toGraphX((float) lx, node.box.x), g.toGraphY((float) ly, node.box.y), 12f / Math.min(1f, g.zoom));
        if (end != null) g.tryConnect(new Graph.Hit(wire.node, wire.port), end);
        wire = null;
        node.markDirty(UiNode.DIRTY_PAINT);
    }

    private void updateTimelinePlayhead(UiNode node, double lx) {
        if (node.timelinePlayhead == null) return;
        float frac = Math.clamp((float) ((lx - node.box.x - 72f) / Math.max(1f, node.box.w - 80f)), 0f, 1f);
        node.timelinePlayhead.set(frac * node.timelineDuration);
        node.markDirty(UiNode.DIRTY_PAINT);
    }

    // ---- 焦点和命中 ----

    public void setFocus(UiNode next) {
        if (next == focused) return;
        UiNode was = focused;
        focused = next;
        if (was != null) {
            was.ring = false;
            was.setFocused(false);
            if (was.onEvent != null && !was.disposed) was.onEvent.accept(new UiEvent(UiEvent.Kind.FOCUS_OUT, 0, 0, 0, 0, 0, (char) 0, 0, 0));
        }
        if (next != null) {
            next.setFocused(true);
            if (next.onEvent != null) next.onEvent.accept(new UiEvent(UiEvent.Kind.FOCUS_IN, 0, 0, 0, 0, 0, (char) 0, 0, 0));
        }
    }

    private void cycleFocus(UiNode root, boolean reverse) {
        List<UiNode> list = new ArrayList<>();
        collectFocusable(root, list);
        if (list.isEmpty()) return;
        int idx = list.indexOf(focused);
        setFocus(list.get(idx < 0 ? (reverse ? list.size() - 1 : 0) : Math.floorMod(idx + (reverse ? -1 : 1), list.size())));
        focused.ring = true;
        focused.markDirty(UiNode.DIRTY_STYLE | UiNode.DIRTY_PAINT);
    }

    private static void collectFocusable(UiNode n, List<UiNode> out) {
        Style s = n.computedStyle != null ? n.computedStyle : n.inlineStyle;
        if (s.effDisplay() == Style.Display.NONE) return;
        if (n.focusable && n.enabled) out.add(n);
        if ("collapsible".equals(n.type) && !n.checked) return;
        for (UiNode c : n.children) collectFocusable(c, out);
    }

    private static UiNode hitTest(UiNode node, double mx, double my, float offX, float offY) {
        Style s = node.computedStyle != null ? node.computedStyle : node.inlineStyle;
        if (s.effDisplay() == Style.Display.NONE) return null;
        boolean inside = node.box.contains(mx + offX, my + offY);
        if (!inside && s.effOverflow() != Style.Overflow.VISIBLE) return null;
        if ("collapsible".equals(node.type) && !node.checked) return inside ? node : null;
        boolean scroll = s.effOverflow() == Style.Overflow.SCROLL;
        for (int i = node.children.size() - 1; i >= 0; i--) {
            UiNode hit = hitTest(node.children.get(i), mx, my, offX + (scroll ? node.scrollX : 0f), offY + (scroll ? node.scrollY : 0f));
            if (hit != null) return hit;
        }
        return inside ? node : null;
    }

    private static UiNode findFocusable(UiNode n) {
        for (UiNode cur = n; cur != null; cur = cur.parent) if (cur.focusable && cur.enabled) return cur;
        return null;
    }

    private static UiNode findClickableOrSelf(UiNode n) {
        for (UiNode cur = n; cur != null; cur = cur.parent) {
            if (cur.onClick != null || cur.onDrag != null) return cur;
            switch (cur.type) {
                case "button", "toggle", "checkbox", "radio", "slider", "numberfield" -> { return cur; }
                default -> {}
            }
        }
        return n;
    }

    private static boolean isAncestorOrSelf(UiNode ancestor, UiNode node) {
        for (UiNode cur = node; cur != null; cur = cur.parent) if (cur == ancestor) return true;
        return false;
    }

    private static void dispatchBubble(UiNode target, UiEvent ev) {
        for (UiNode cur = target; cur != null && !ev.propagationStopped(); cur = cur.parent) if (cur.onEvent != null) cur.onEvent.accept(ev);
    }

    public void clear() {
        pointed = null;
        hovered = pressed = focused = openDropdown = scrolling = auto = null;
        graphNode = null;
        moving = null;
        wire = null;
        selecting = false;
        gliding.clear();
    }
}
