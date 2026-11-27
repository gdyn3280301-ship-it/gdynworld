package com.gaodynasty.gdynworld.internal.client.ui;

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
 * LDLib2-style desktop window: outlined + bevelled frame with slightly cut corners, a dark title
 * bar you drag to move it, all four edges and corners draggable to resize it (with matching
 * cursors), and chunky title buttons (collapse, close). Everything follows the mouse 1:1.
 * <p>
 * Collapsing shrinks the window to a compact title strip at its right end, and expanding grows
 * it back to the left, so the title buttons stay under the mouse. The strip can be dragged
 * anywhere (also to the far left); near a screen edge the expanded window is pushed back on screen. {@link #resetLayout()} puts
 * the window back to its initial position and size.
 * <p>
 * Position, size, collapsed and open state are remembered per window id for the session.
 * Hit-testing uses exactly the rectangle that was last drawn.
 */
public class UiWindow {
    /** Outline + lit line (2) + 12 rows of title area + separator row. */
    public static final int TITLE_HEIGHT = 15;
    /** Outline + bevel on the left/right/bottom. */
    public static final int BORDER = 2;
    /** Space kept free at the bottom of the screen (the status bar), set by the owning screen. */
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
    /** Left edge of the title strip while collapsed. */
    private int stripX;
    private boolean visible;
    private boolean collapsed;

    /** Last drawn frame rectangle (what hit-testing uses). */
    private int fx, fy, fw, fh;

    private Edge mode = Edge.NONE;
    private double grabX, grabY;
    private int startX, startY, startW, startH;
    private int pressedButton = -1;

    public UiWindow(String id, Component title, int x, int y, int width, int contentHeight,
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

    // ---- state ----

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

    /** Visible and not collapsed: the content is on screen and usable. */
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
            // Keep the strip's right end (where the buttons are) in place: the window grows to the
            // left. Only if that would leave the screen does it get pushed right / up.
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

    /** Back to the initial position and size, expanded. */
    public void resetLayout() {
        x = defaultX;
        y = defaultY;
        width = defaultWidth;
        contentHeight = defaultContentHeight;
        collapsed = false;
        clampToScreen();
        updateFrameRect(Minecraft.getInstance().font);
    }

    // ---- geometry ----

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

    /** Keeps the window (or its strip) on screen. */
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

    // ---- rendering ----

    public void render(GuiGraphics g, Font font, int mouseX, int mouseY) {
        updateFrameRect(font);
        if (!visible) {
            return;
        }
        UiDraw.raised(g, fx, fy, fw, fh, UiTheme.BODY, 1.0F);

        // Title bar inside the outline/bevel, with a dark separator row under it.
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
            case MOVE -> UiCursor.request(UiCursor.Shape.MOVE);
            case LEFT, RIGHT -> UiCursor.request(UiCursor.Shape.RESIZE_H);
            case TOP, BOTTOM -> UiCursor.request(UiCursor.Shape.RESIZE_V);
            case TOP_LEFT, BOTTOM_RIGHT -> UiCursor.request(UiCursor.Shape.RESIZE_NWSE);
            case TOP_RIGHT, BOTTOM_LEFT -> UiCursor.request(UiCursor.Shape.RESIZE_NESW);
            default -> { }
        }
    }

    /** Title buttons sit centred in the title area: the same 1px gap above and below. */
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

    // ---- input ----

    /** Title buttons, title drag, edge resize. Returns true if consumed. */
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
                x = startX + startW - newW; // the opposite edge stays put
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

    /** Which resize edge/corner is under the mouse. The top edge is the outermost 3px of the title. */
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
