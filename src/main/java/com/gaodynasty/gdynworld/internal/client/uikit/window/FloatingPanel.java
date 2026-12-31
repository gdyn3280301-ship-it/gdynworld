package com.gaodynasty.gdynworld.internal.client.uikit.window;

import com.gaodynasty.gdynworld.api.ui.Cursor;

import com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcon;

import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

import java.util.HashMap;
import java.util.Map;

/**
 * 桌面窗口：外观轮廓 + 铃声框，稍有剪切的角，拖动它时要拖动的深色标题栏，所有四个边角可以拖动以调整大小( 带有匹配的光标), 以及块状标题按钮( 拼接，关闭)。每件事都跟随鼠标 1: 1。
 * <p>
 * 折叠将窗口缩窄到右端的紧凑标题条，并扩展到左侧，所以标题按钮会留在鼠标下。条可以拖拽到任何地方(同样拖拽到左侧);在屏幕边缘附近，扩展窗口会被推回屏幕上。
 * {@link #resetLayout()}将窗口放回初始位置和大小。
 * <p>
 * 位置、 大小、 崩溃和打开状态会被记住每个会话的窗口 ID。 Hit-testing 精确使用上次绘制的矩形。
 */
public class FloatingPanel {
    /** 大纲+点字行(2)+12行标题区+分隔行。 */
    public static final int TITLE_HEIGHT = 15;
    /** 提纲 + bevel on left/right/bottom。 */
    public static final int BORDER = 2;
    /** 屏幕底部(状态栏)的空间保持自由，由自有屏幕设置。 */
    public static int bottomReserve = 0;
    private static final int BUTTON = 10;
    private static final int EDGE = 3;

    private static final Map<String, int[]> REMEMBERED = new HashMap<>();

    private static final Map<Character, Integer> ICON_PALETTE = Map.of('#', 0xFFD8D4E0);
    private static final PixelIcon ICON_COLLAPSE = new PixelIcon(ICON_PALETTE,
            ".....",
            ".....",
            "#####",
            ".....",
            ".....");
    private static final PixelIcon ICON_EXPAND = new PixelIcon(ICON_PALETTE,
            "#####",
            "#...#",
            "#...#",
            "#...#",
            "#####");
    private static final PixelIcon ICON_CLOSE = new PixelIcon(ICON_PALETTE,
            "#...#",
            ".#.#.",
            "..#..",
            ".#.#.",
            "#...#");

    public enum Edge { NONE, MOVE, LEFT, RIGHT, TOP, BOTTOM, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

    private final String id;
    private Component title;
    private final boolean resizable;
    private final boolean collapsible;
    private final boolean closable;
    private final int minWidth;
    private final int minContentHeight;
    private final int defaultX, defaultY, defaultWidth, defaultContentHeight;

    private int x, y, width, contentHeight;
    /** 标题条的左边缘在崩溃时。 */
    private int stripX;
    private boolean visible;
    private boolean collapsed;

    /** 最后绘制的框架矩形 (试验使用的方法). */
    private int fx, fy, fw, fh;

    private Edge mode = Edge.NONE;
    private double grabX, grabY;
    private int startX, startY, startW, startH;
    private int pressedButton = -1;

    public FloatingPanel(String id, Component title, int x, int y, int width, int contentHeight,
                    boolean resizable, boolean collapsible, boolean closable, boolean openByDefault) {
        this.id = id;
        this.title = title;
        this.resizable = resizable;
        this.collapsible = collapsible;
        this.closable = closable;
        this.minWidth = resizable ? Math.min(width, 120) : width;
        this.minContentHeight = resizable ? Math.min(contentHeight, 30) : contentHeight;
        this.defaultX = x;
        this.defaultY = y;
        this.defaultWidth = width;
        this.defaultContentHeight = contentHeight;
        int[] saved = REMEMBERED.get(id);
        if (saved != null) {
            this.x = saved[0];
            this.y = saved[1];
            this.width = resizable ? saved[2] : width;
            this.contentHeight = resizable ? saved[3] : contentHeight;
            this.collapsed = saved[4] != 0;
            this.visible = saved[5] != 0;
            this.stripX = saved[6];
        } else {
            this.x = x;
            this.y = y;
            this.width = width;
            this.contentHeight = contentHeight;
            this.visible = openByDefault;
        }
        updateFrameRect(Minecraft.getInstance().font);
    }

    // ---- 国家 ----

    public String id() {
        return id;
    }

    public void setTitle(Component title) {
        this.title = title;
    }

    public boolean isVisible() {
        return visible;
    }

    public void setVisible(boolean visible) {
        this.visible = visible;
        if (!visible) {
            mode = Edge.NONE;
        }
        remember();
    }

    public void toggleVisible() {
        setVisible(!visible);
    }

    /** 可见且未崩溃：内容在屏幕上，可用。 */
    public boolean isOpen() {
        return visible && !collapsed;
    }

    public boolean isInteracting() {
        return mode != Edge.NONE;
    }

    public void toggleCollapsed() {
        if (!collapsible) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        if (collapsed) {
            // 保持条的右端( 按钮所在的地方) 位置：窗口长到
            // 只有当它离开屏幕时，它会被推向右上。
            int cw = collapsedWidth(font);
            collapsed = false;
            x = stripX + cw - width;
            var window = Minecraft.getInstance().getWindow();
            int maxBottom = window.getGuiScaledHeight() - bottomReserve;
            int fullHeight = TITLE_HEIGHT + contentHeight + BORDER;
            if (y + fullHeight > maxBottom) {
                y = maxBottom - fullHeight;
            }
        } else {
            stripX = x + width - collapsedWidth(font);
            collapsed = true;
        }
        clampToScreen();
        updateFrameRect(font);
    }

    /** 展开窗口，并恢复初始位置和大小。 */
    public void resetLayout() {
        x = defaultX;
        y = defaultY;
        width = defaultWidth;
        contentHeight = defaultContentHeight;
        collapsed = false;
        clampToScreen();
        updateFrameRect(Minecraft.getInstance().font);
    }

    // ---- 几何 ----

    public int contentX() {
        return x + BORDER;
    }

    public int contentY() {
        return y + TITLE_HEIGHT;
    }

    public int contentWidth() {
        return width - BORDER * 2;
    }

    public int contentHeight() {
        return contentHeight;
    }

    public boolean contains(double mx, double my) {
        if (!visible) {
            return false;
        }
        boolean inFrame = mx >= fx && mx < fx + fw && my >= fy && my < fy + fh;
        return inFrame || edgeAt(mx, my) != Edge.NONE;
    }

    /** 保持窗户 (或其条纹) 在屏幕上。 */
    public void clampTo(int screenWidth, int screenHeight) {
        int maxY = Math.max(0, screenHeight - bottomReserve - TITLE_HEIGHT);
        if (collapsed) {
            int cw = collapsedWidth(Minecraft.getInstance().font);
            stripX = Mth.clamp(stripX, 0, Math.max(0, screenWidth - cw));
        } else {
            width = Math.min(width, screenWidth);
            x = Mth.clamp(x, 0, Math.max(0, screenWidth - width));
        }
        y = Mth.clamp(y, 0, maxY);
        remember();
    }

    private void clampToScreen() {
        var window = Minecraft.getInstance().getWindow();
        clampTo(window.getGuiScaledWidth(), window.getGuiScaledHeight());
    }

    private int collapsedWidth(Font font) {
        return Math.min(width, font.width(title) + 14 + buttonCount() * (BUTTON + 1) + 4);
    }

    private void updateFrameRect(Font font) {
        if (collapsed) {
            fx = stripX;
            fw = collapsedWidth(font);
            fh = TITLE_HEIGHT;
        } else {
            fx = x;
            fw = width;
            fh = TITLE_HEIGHT + contentHeight + BORDER;
        }
        fy = y;
    }

    private int buttonCount() {
        return (collapsible ? 1 : 0) + (closable ? 1 : 0);
    }

    // ---- 翻译 ----

    public void render(GuiGraphics g, Font font, int mouseX, int mouseY) {
        updateFrameRect(font);
        if (!visible) {
            return;
        }
        UiDraw.raised(g, fx, fy, fw, fh, UiTheme.BODY, 1.0F);

        // 标题条在outline/bevel内，其下面有一个黑暗的分隔行。
        boolean hot = mode == Edge.MOVE || onTitle(mouseX, mouseY);
        int tTop = fy + 2, tBottom = fy + TITLE_HEIGHT - 1;
        g.fill(fx + 2, tTop, fx + fw - 2, tBottom, hot ? UiTheme.TITLE_HOT : UiTheme.TITLE);
        if (!collapsed) {
            g.fill(fx + 1, tBottom, fx + fw - 1, tBottom + 1, UiTheme.OUTLINE);
        }
        int textMax = fw - 10 - buttonCount() * (BUTTON + 1);
        int textY = tTop + (tBottom - tTop - 7) / 2;
        g.drawString(font, font.plainSubstrByWidth(title.getString(), Math.max(0, textMax)), fx + 5, textY, UiTheme.TEXT, false);

        int by = buttonY();
        int bx = fx + fw - 3 - BUTTON;
        if (closable) {
            titleButton(g, bx, by, mouseX, mouseY, ICON_CLOSE, 0);
            bx -= BUTTON + 1;
        }
        if (collapsible) {
            titleButton(g, bx, by, mouseX, mouseY, collapsed ? ICON_EXPAND : ICON_COLLAPSE, 1);
        }

        Edge cursorEdge = mode != Edge.NONE ? mode : edgeAt(mouseX, mouseY);
        switch (cursorEdge) {
            case MOVE -> UiCursor.request(Cursor.MOVE);
            case LEFT, RIGHT -> UiCursor.request(Cursor.RESIZE_X);
            case TOP, BOTTOM -> UiCursor.request(Cursor.RESIZE_Y);
            case TOP_LEFT, BOTTOM_RIGHT -> UiCursor.request(Cursor.RESIZE_DOWN);
            case TOP_RIGHT, BOTTOM_LEFT -> UiCursor.request(Cursor.RESIZE_UP);
            default -> { }
        }
    }

    /** 标题按钮坐落在标题区中心：上下同1px间隙。 */
    private int buttonY() {
        int tTop = fy + 2, tBottom = fy + TITLE_HEIGHT - 1;
        return tTop + (tBottom - tTop - BUTTON) / 2;
    }

    private void titleButton(GuiGraphics g, int bx, int by, int mouseX, int mouseY, PixelIcon icon, int index) {
        boolean hover = mouseX >= bx && mouseX < bx + BUTTON && mouseY >= by && mouseY < by + BUTTON;
        boolean held = hover && pressedButton == index;
        UiDraw.button(g, bx, by, BUTTON, BUTTON, hover ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON, held);
        UiDraw.iconCentered(g, icon, UiDraw.faceCenter(bx, BUTTON, held), UiDraw.faceCenter(by, BUTTON, held), 0);
    }

    // ---- 输入 ----

    /** 标题按钮、 标题拖拽、 边缘大小调整。如果已耗尽，返回 true。 */
    public boolean mouseClicked(double mx, double my, int button) {
        if (!visible || button != 0) {
            return false;
        }
        int by = buttonY();
        int bx = fx + fw - 3 - BUTTON;
        if (my >= by && my < by + BUTTON) {
            if (closable) {
                if (mx >= bx && mx < bx + BUTTON) {
                    pressedButton = 0;
                    click();
                    setVisible(false);
                    return true;
                }
                bx -= BUTTON + 1;
            }
            if (collapsible && mx >= bx && mx < bx + BUTTON) {
                pressedButton = 1;
                click();
                toggleCollapsed();
                return true;
            }
        }
        Edge edge = edgeAt(mx, my);
        if (edge != Edge.NONE) {
            begin(edge, mx, my);
            return true;
        }
        if (onTitle(mx, my)) {
            begin(Edge.MOVE, mx, my);
            return true;
        }
        return false;
    }

    public boolean mouseDragged(double mx, double my) {
        if (mode == Edge.NONE) {
            return false;
        }
        int dx = (int) Math.round(mx - grabX);
        int dy = (int) Math.round(my - grabY);
        if (mode == Edge.MOVE) {
            if (collapsed) {
                stripX = startX + dx;
            } else {
                x = startX + dx;
            }
            y = startY + dy;
        } else {
            boolean left = mode == Edge.LEFT || mode == Edge.TOP_LEFT || mode == Edge.BOTTOM_LEFT;
            boolean right = mode == Edge.RIGHT || mode == Edge.TOP_RIGHT || mode == Edge.BOTTOM_RIGHT;
            boolean top = mode == Edge.TOP || mode == Edge.TOP_LEFT || mode == Edge.TOP_RIGHT;
            boolean bottom = mode == Edge.BOTTOM || mode == Edge.BOTTOM_LEFT || mode == Edge.BOTTOM_RIGHT;
            if (right) {
                width = Math.max(minWidth, startW + dx);
            }
            if (left) {
                int newW = Math.max(minWidth, startW - dx);
                x = startX + startW - newW; // 相反边缘保持在位置
                width = newW;
            }
            if (bottom) {
                contentHeight = Math.max(minContentHeight, startH + dy);
            }
            if (top) {
                int newH = Math.max(minContentHeight, startH - dy);
                y = startY + startH - newH;
                contentHeight = newH;
            }
        }
        clampToScreen();
        updateFrameRect(Minecraft.getInstance().font);
        return true;
    }

    public boolean mouseReleased() {
        boolean was = mode != Edge.NONE;
        mode = Edge.NONE;
        pressedButton = -1;
        return was;
    }

    private void begin(Edge mode, double mx, double my) {
        this.mode = mode;
        grabX = mx;
        grabY = my;
        startX = collapsed ? stripX : x;
        startY = y;
        startW = width;
        startH = contentHeight;
    }

    private boolean onTitle(double mx, double my) {
        int buttonsLeft = fx + fw - 3 - buttonCount() * (BUTTON + 1);
        int top = resizable && !collapsed ? fy + EDGE : fy;
        return visible && mx >= fx && mx < buttonsLeft && my >= top && my < fy + TITLE_HEIGHT;
    }

    /** 鼠标下面是哪个 edge/corner。 顶端是标题的最外侧 3px。 */
    private Edge edgeAt(double mx, double my) {
        if (!visible || !resizable || collapsed) {
            return Edge.NONE;
        }
        int right = fx + fw, bottom = fy + fh;
        boolean inX = mx >= fx - EDGE && mx < right + EDGE;
        boolean inY = my >= fy - EDGE && my < bottom + EDGE;
        if (!inX || !inY) {
            return Edge.NONE;
        }
        boolean nearLeft = mx < fx + EDGE;
        boolean nearRight = mx >= right - EDGE;
        boolean nearTop = my < fy + EDGE;
        boolean nearBottom = my >= bottom - EDGE;
        if (nearTop && nearLeft) return Edge.TOP_LEFT;
        if (nearTop && nearRight) return Edge.TOP_RIGHT;
        if (nearBottom && nearLeft) return Edge.BOTTOM_LEFT;
        if (nearBottom && nearRight) return Edge.BOTTOM_RIGHT;
        if (nearLeft) return Edge.LEFT;
        if (nearRight) return Edge.RIGHT;
        if (nearTop) return Edge.TOP;
        if (nearBottom) return Edge.BOTTOM;
        return Edge.NONE;
    }

    private static void click() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    private void remember() {
        REMEMBERED.put(id, new int[] {x, y, width, contentHeight, collapsed ? 1 : 0, visible ? 1 : 0, stripX});
    }
}
