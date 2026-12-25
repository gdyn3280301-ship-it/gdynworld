package com.gaodynasty.gdynworld.internal.client.uikit;

import com.gaodynasty.gdynworld.api.render.InlineView;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Cursor;
import com.gaodynasty.gdynworld.api.ui.EditHistory;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.Theme;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiCommand;
import com.gaodynasty.gdynworld.internal.client.uikit.debug.UiInspectorOverlay;
import com.gaodynasty.gdynworld.internal.client.uikit.input.UiInput;
import com.gaodynasty.gdynworld.internal.client.uikit.layout.LayoutEngine;
import com.gaodynasty.gdynworld.internal.client.uikit.layout.TextMeasure;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiBackdrop;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiBoxShader;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiCanvas;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiIcons;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiPainter;
import com.gaodynasty.gdynworld.internal.client.uikit.style.StyleResolver;
import com.gaodynasty.gdynworld.internal.client.uikit.style.Themes;
import com.gaodynasty.gdynworld.internal.client.uikit.style.UssParser;
import com.gaodynasty.gdynworld.internal.client.uikit.text.Labels;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 一棵控件树连同它的浮层：重建、排版、画、分发输入。
 * 画在哪由外面定：游戏里的界面（{@link UiScreen}）、单独的系统窗口、世界里的面板都用它。
 */
public final class UiHost {
    private static final float ROW = UiInput.ROW;

    /** 正在处理输入的那个，右键菜单和通知弹在它上面。 */
    private static @Nullable UiHost active;

    public static @Nullable UiHost active() { return active; }

    public final UiNode root = new UiNode("root");
    public final UiInput input = new UiInput();
    private final UiPainter painter = new UiPainter();
    private final UiInspectorOverlay inspector = new UiInspectorOverlay();
    private Consumer<Build> content;
    private Theme theme = Themes.active();
    private @Nullable UssParser.Sheet sheet;
    private Supplier<List<UiCommand>> commands = List::of;
    private Supplier<@Nullable EditHistory> history = () -> null;
    private final List<UiPainter.ToastItem> toasts = new ArrayList<>();

    private int width, height, stamp, draws;
    private float scale = -1f;
    private long last;
    private Cursor cursor = Cursor.ARROW;

    private @Nullable List<UiCommand> menu;
    private float menuX, menuY, menuW;
    private boolean palette;
    private String query = "";
    private int picked;

    public UiHost(Consumer<Build> content) {
        this.content = content;
        root.inlineStyle.display(Style.Display.FLEX).direction(Style.Direction.COLUMN).alignItems(Style.Align.CENTER).justifyContent(Style.Justify.CENTER);
        root.scopeBuilder = this::build;
        input.smooth = true;
        root.markDirty(UiNode.DIRTY_ALL);
    }

    public UiHost sheet(@Nullable UssParser.Sheet sheet) {
        this.sheet = sheet;
        return this;
    }

    public UiHost commands(Supplier<List<UiCommand>> commands, Supplier<@Nullable EditHistory> history) {
        this.commands = commands;
        this.history = history;
        return this;
    }

    /** 界面自己写的样式表，写错的地方进日志。 */
    public static @Nullable UssParser.Sheet parse(com.gaodynasty.gdynworld.api.ui.View view) {
        String raw = view.internalStylesheet();
        if (raw == null || raw.isBlank()) return null;
        var parsed = UssParser.parse(view.getClass().getSimpleName() + ".uss", raw);
        for (var d : parsed.errors()) com.mojang.logging.LogUtils.getLogger().warn("[UIKit] {}", d);
        return parsed;
    }

    public void content(Consumer<Build> content) {
        this.content = content;
        rebuild();
    }

    private @Nullable String key;

    /** 里面的窗口能关、能拉大小，位置和大小按 {@code key} 记住。 */
    public void window(String key, Runnable close) {
        this.key = key;
        input.closer = close;
    }

    private void place() {
        if (key == null) return;
        for (UiNode n : root.children) {
            if (n.placed || !n.type.equals("window")) continue;
            n.placed = true;
            String kept = UiMemory.get("window." + key);
            if (kept == null) continue;
            try {
                String[] p = kept.split(",");
                n.moveX = Float.parseFloat(p[0]);
                n.moveY = Float.parseFloat(p[1]);
                n.sizeW = Float.parseFloat(p[2]);
                n.sizeH = Float.parseFloat(p[3]);
            } catch (RuntimeException e) {
                UiMemory.put("window." + key, null);
            }
        }
    }

    private void remember() {
        if (key == null) return;
        for (UiNode n : root.children) if (n.type.equals("window") && n.placed) {
            boolean usual = n.moveX == 0 && n.moveY == 0 && Float.isNaN(n.sizeW);
            UiMemory.put("window." + key, usual ? null : n.moveX + "," + n.moveY + "," + n.sizeW + "," + n.sizeH);
            return;
        }
    }

    public void rebuild() { root.markDirty(UiNode.DIRTY_ALL); }

    private void build() { content.accept(Build.active()); }

    public void size(int w, int h) {
        if (w == width && h == height) return;
        width = w;
        height = h;
        root.inlineStyle.width(w).height(h);
        root.markDirty(UiNode.DIRTY_STYLE | UiNode.DIRTY_LAYOUT | UiNode.DIRTY_PAINT);
    }

    private static void dirtyAll(UiNode n) {
        n.dirty |= UiNode.DIRTY_STYLE | UiNode.DIRTY_LAYOUT | UiNode.DIRTY_PAINT;
        n.subtreeDirty = true;
        for (UiNode c : n.children) dirtyAll(c);
    }

    /** 大小变了的告诉一声；它要是因此改了状态，下一轮接着重建。 */
    private static void sized(UiNode n) {
        if (n.onSize != null && (n.toldW != n.box.w || n.toldH != n.box.h)) {
            n.toldW = n.box.w;
            n.toldH = n.box.h;
            n.onSize.sized(n.box.w, n.box.h);
        }
        for (int i = 0; i < n.children.size(); i++) sized(n.children.get(i));
    }

    private static void clean(UiNode n) {
        n.subtreeDirty = false;
        for (UiNode c : n.children) clean(c);
    }

    /** 重建、排版，不画。返回重建了几段、排了几个控件。 */
    public int[] update() {
        float now = UiCanvas.scale();
        if (now != scale || stamp != Labels.stamp() || theme != Themes.active()) {
            scale = now;
            stamp = Labels.stamp();
            theme = Themes.active();
            dirtyAll(root);
        }
        int rebuilt = 0, laid = 0;
        // 列表第一次排版才知道自己多高，按高度补行后要再排一次
        for (int pass = 0; pass < 3 && root.subtreeDirty; pass++) {
            rebuilt += Build.flushRebuilds(root);
            place();
            StyleResolver.resolveTree(root, theme, Themes.activeSheet(), sheet, width);
            if ((root.dirty & UiNode.DIRTY_LAYOUT) != 0) laid += new LayoutEngine(TextMeasure.cached(Labels::measure, 512), scale).layout(root, width, height);
            clean(root);
            sized(root);
        }
        return new int[]{rebuilt, laid};
    }

    public void frame(GuiGraphics g, float mx, float my) {
        long start = System.nanoTime(), now = Util.getMillis();
        int[] did = update();
        input.glide(Math.min(0.1f, (now - last) / 1000f));
        last = now;
        if (root.subtreeDirty) update();   // 列表滚动后补行
        boolean glass = theme.number("--glass", 0f) > 0;
        if (glass && !UiCanvas.detached()) {
            g.flush();
            UiBackdrop.capture();
        }
        painter.paint(g, root, theme, input, mx, my);
        toasts.removeIf(t -> now >= t.expireMs());
        g.flush();
        // 浮层盖在物品图标前面，那些有深度
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        if (!UiCanvas.detached() && (UiPainter.frost() > 0 || glass && (menu != null || palette || input.openDropdown() != null || !toasts.isEmpty()))) UiBackdrop.capture();
        if (menu == null && !palette) painter.overlay(toasts, 0, 0, width, height);
        if (menu != null) menu(g, mx, my);
        if (palette) palette(g);
        if (picking != null) loupe(g, mx, my);
        g.flush();
        draws = painter.drawCalls();
        inspector.recordFrame(did[0], did[1], draws, (System.nanoTime() - start) / 1_000_000f);
        inspector.render(g, input.hovered(), theme, width, height);
        g.pose().popPose();
        cursor = picking != null ? Cursor.CROSS : menu != null || palette ? Cursor.ARROW : input.cursor(mx, my);
    }

    private java.util.function.@Nullable IntConsumer picking;
    private int pixel;

    /** 吸管：接下来点哪就取哪的颜色，Esc 或右键不取。 */
    public void pick(java.util.function.IntConsumer then) { picking = then; }

    /** 刚画完，从画面上读鼠标下面那个点。 */
    private void loupe(GuiGraphics g, float mx, float my) {
        g.flush();
        int px = Math.round(mx * scale), py = UiCanvas.height() - 1 - Math.round(my * scale);
        if (px >= 0 && py >= 0 && px < UiCanvas.width() && py < UiCanvas.height()) try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
            var out = stack.malloc(4);
            org.lwjgl.opengl.GL11C.glReadPixels(px, py, 1, 1, org.lwjgl.opengl.GL11C.GL_RGBA, org.lwjgl.opengl.GL11C.GL_UNSIGNED_BYTE, out);
            pixel = 0xFF000000 | (out.get(0) & 255) << 16 | (out.get(1) & 255) << 8 | out.get(2) & 255;
        }
        float x = Math.min(mx + 12, width - 92), y = Math.min(my + 12, height - 30);
        UiBoxShader.drawBox(g, x, y, 86, 24, UiPainter.panel(theme, 6, 12), 1f);
        UiBoxShader.drawBox(g, x + 4, y + 4, 16, 16, new Style().background(pixel).border(1, 0x80FFFFFF).radius(4), 1f);
        InlineView.draw(Labels.line(String.format(java.util.Locale.ROOT, "#%06X", pixel & 0xFFFFFF), 11, 60), g, x + 26, y + 5, theme.color("--text", 0xFFECEDEF));
    }

    /** 上一帧处理器花在这个界面上的毫秒数（重建、排版、画）。 */
    public float frameMs() { return inspector.frameMs(); }
    /** 上一帧提交了几次显卡绘制。 */
    public int draws() { return draws; }
    public Theme theme() { return theme; }
    public Cursor cursor() { return cursor; }
    /** 正在打字时光标的左、上、高，输入法跟着它。只收数字的不算，那里不要输入法。 */
    public float @Nullable [] caret() {
        if (palette) return new float[]{(width - paletteW()) / 2 + 30 + Labels.width(query, 13), paletteY() + 8, 16};
        UiNode drop = input.openDropdown();
        if (drop != null) {   // 列表开着时打的字用来筛选
            var p = UiInput.popup(drop, 0, height);
            return new float[]{p.x(), p.y() - 18, 18};
        }
        return input.editable() == null || input.editable().type.equals("numberfield") ? null : painter.caret();
    }

    public void toast(String message, Ui.ToastKind kind) { toast(message, kind, "", null); }

    /** 带按钮的留久一点，点按钮就做。 */
    public void toast(String message, Ui.ToastKind kind, String action, @Nullable Runnable run) {
        long now = Util.getMillis();
        toasts.add(new UiPainter.ToastItem(message, kind, now, now + (run == null ? 3500L : 8000L), run == null ? "" : action, run));
        if (toasts.size() > 6) toasts.removeFirst();
    }

    public void menu(List<UiCommand> items, float x, float y) {
        menu = items.isEmpty() ? null : List.copyOf(items);
        menuX = x;
        menuY = y;
        menuW = 90;
        for (var c : items) menuW = Math.max(menuW, Labels.width(c.title(), 12) + (c.shortcut() == null || c.shortcut().isEmpty() ? 0 : Labels.width(c.shortcut(), 11) + 20) + 24);
    }

    private float menuLeft() { return Math.max(4, Math.min(width - menuW - 4, menuX)); }

    private float menuTop() {
        float h = menu.size() * ROW + 6;
        return Math.max(4, menuY + h > height - 4 ? menuY - h : menuY);
    }

    private int menuRow(double mx, double my) {
        if (mx < menuLeft() || mx > menuLeft() + menuW) return -1;
        int i = (int) Math.floor((my - menuTop() - 3) / ROW);
        return i >= 0 && i < menu.size() ? i : -1;
    }

    private void menu(GuiGraphics g, float mx, float my) {
        float x = menuLeft(), y = menuTop();
        UiBoxShader.drawBox(g, x, y, menuW, menu.size() * ROW + 6, UiPainter.panel(theme, 8, 18), 1f);
        int over = menuRow(mx, my);
        for (int i = 0; i < menu.size(); i++) command(g, menu.get(i), x + 3, y + 3 + i * ROW, menuW - 6, ROW, i == over);
    }

    private void command(GuiGraphics g, UiCommand c, float x, float y, float w, float h, boolean on) {
        if (on) UiBoxShader.drawBox(g, x, y + 1, w, h - 2, new Style().background(theme.color("--accent", 0xFF6C9EF8)).radius(5f), 1f);
        int text = theme.color(on ? "--on-accent" : "--text", 0xFFECEDEF);
        float right = 0;
        if (c.shortcut() != null && !c.shortcut().isEmpty()) {
            var s = Labels.line(c.shortcut(), 11, w / 2);
            right = s.width() + 12;
            InlineView.draw(s, g, x + w - s.width() - 8, y + (h - s.height()) / 2, on ? text : theme.color("--text-muted", 0xFF9A9EA8));
        }
        var l = Labels.line(c.title(), 12, w - 16 - right);
        InlineView.draw(l, g, x + 8, y + (h - l.height()) / 2, text);
    }

    private List<UiCommand> matches() { return UiCommand.filter(commands.get(), query); }

    private float paletteW() { return Math.min(340f, width - 24f); }
    private float paletteY() { return Math.max(16f, height * 0.14f); }
    private int paletteRows() { return Math.max(1, Math.min(9, (int) ((height - paletteY() - 50) / ROW))); }

    /** 选中的在第几页。 */
    private int paletteFirst() { return Math.max(0, picked - paletteRows() + 1); }

    private void palette(GuiGraphics g) {
        var list = matches();
        int first = paletteFirst(), shown = Math.min(paletteRows(), list.size() - first);
        float w = paletteW(), x = (width - w) / 2, y = paletteY();
        UiBoxShader.drawBox(g, x, y, w, 34 + Math.max(1, shown) * ROW + 6, UiPainter.panel(theme, 10, 26), 1f);
        UiIcons.draw(g, "search", x + 9, y + 9, 14, theme.color("--text-muted", 0xFF9A9EA8));
        var l = Labels.line(query.isEmpty() ? Component.translatable("ui.gdynworld.palette.hint").getString() : com.gaodynasty.gdynworld.api.render.InlineText.escape(query), 13, w - 44);
        InlineView.draw(l, g, x + 30, y + 16 - l.height() / 2, theme.color(query.isEmpty() ? "--text-muted" : "--text", 0xFFECEDEF));
        UiBoxShader.drawBox(g, x + 8, y + 31, w - 16, 1, new Style().background(theme.color("--line", 0x24FFFFFF)), 1f);
        for (int i = 0; i < shown; i++) command(g, list.get(first + i), x + 5, y + 35 + i * ROW, w - 10, ROW, first + i == picked);
        if (shown <= 0) InlineView.draw(Labels.line(Component.translatable("ui.gdynworld.palette.empty").getString(), 12, w - 40), g, x + 14, y + 38, theme.color("--text-muted", 0xFF9A9EA8));
    }

    private void run(UiCommand c) {
        menu = null;
        palette = false;
        if (c.action() != null) c.action().run();
    }

    // ---- 输入。每个入口都记下自己是正在用的那个 ----

    public void move(double mx, double my) {
        active = this;
        input.mouseMove(root, mx, my);
    }

    public boolean press(double mx, double my, int button, int mods) {
        active = this;
        if (picking != null) {
            if (button == 0) picking.accept(pixel);
            picking = null;
            return true;
        }
        var toast = painter.toastAt(mx, my);
        if (toast != null && toasts.remove(toast)) {
            if (toast.run() != null && button == 0) toast.run().run();
            return true;
        }
        if (menu != null) {
            int i = menuRow(mx, my);
            var items = menu;
            menu = null;
            if (i >= 0) run(items.get(i));
            return true;
        }
        if (palette) {
            float w = paletteW(), x = (width - w) / 2;
            int i = (int) Math.floor((my - paletteY() - 35) / ROW);
            var list = matches();
            if (mx >= x && mx <= x + w && i >= 0 && i < paletteRows() && paletteFirst() + i < list.size()) run(list.get(paletteFirst() + i));
            else if (mx < x || mx > x + w || my < paletteY() || i > paletteRows()) palette = false;
            return true;
        }
        boolean used = input.mouseDown(root, mx, my, button, mods);
        UiNode edit = input.editable();
        if (button == 1 && menu == null && edit != null && edit == input.hovered()) {
            menu(List.of(textCommand("cut", "Ctrl+X", GLFW.GLFW_KEY_X), textCommand("copy", "Ctrl+C", GLFW.GLFW_KEY_C),
                    textCommand("paste", "Ctrl+V", GLFW.GLFW_KEY_V), textCommand("all", "Ctrl+A", GLFW.GLFW_KEY_A)), (float) mx, (float) my);
            return true;
        }
        return used;
    }

    private UiCommand textCommand(String name, String keys, int key) {
        return new UiCommand(name, Component.translatable("ui.gdynworld.menu." + name).getString(), keys, () -> input.keyDown(root, key, GLFW.GLFW_MOD_CONTROL));
    }

    public boolean drag(double mx, double my, int button) {
        active = this;
        return input.mouseDrag(root, mx, my, button);
    }

    public boolean release(double mx, double my, int button, int mods) {
        active = this;
        return input.mouseUp(root, mx, my, button, mods);
    }

    public boolean scroll(double mx, double my, double dx, double dy, int mods) {
        active = this;
        if (palette) {
            picked = Math.clamp(picked - (int) Math.signum(dy), 0, Math.max(0, matches().size() - 1));
            return true;
        }
        menu = null;
        return input.mouseScrolled(root, mx, my, dx, dy, mods);
    }

    public boolean key(int key, int mods) {
        active = this;
        boolean ctrl = (mods & GLFW.GLFW_MOD_CONTROL) != 0, shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0;
        if (picking != null && key == GLFW.GLFW_KEY_ESCAPE) {
            picking = null;
            return true;
        }
        if (input.grabsKeys()) return input.keyDown(root, key, mods);
        if (ctrl && shift && key == GLFW.GLFW_KEY_I) {
            inspector.toggle();
            return true;
        }
        if (menu != null) {   // 按什么都先把菜单收掉
            menu = null;
            if (key == GLFW.GLFW_KEY_ESCAPE) return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_P && !commands.get().isEmpty()) {
            palette = !palette;
            query = "";
            picked = 0;
            return true;
        }
        if (palette) {
            var list = matches();
            switch (key) {
                case GLFW.GLFW_KEY_ESCAPE -> palette = false;
                case GLFW.GLFW_KEY_DOWN -> picked = list.isEmpty() ? 0 : (picked + 1) % list.size();
                case GLFW.GLFW_KEY_UP -> picked = list.isEmpty() ? 0 : Math.floorMod(picked - 1, list.size());
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> { if (picked < list.size()) run(list.get(picked)); }
                case GLFW.GLFW_KEY_BACKSPACE -> {
                    if (!query.isEmpty()) query = ctrl ? "" : query.substring(0, query.offsetByCodePoints(query.length(), -1));
                    picked = 0;
                }
                default -> {}
            }
            return true;
        }
        if (ctrl && (key == GLFW.GLFW_KEY_Z || key == GLFW.GLFW_KEY_Y) && !input.textUndo()) {
            EditHistory h = history.get();
            if (h != null) {
                if (key == GLFW.GLFW_KEY_Z && !shift) h.undo(); else h.redo();
                return true;
            }
        }
        if (input.keyDown(root, key, mods)) return true;
        if (key == GLFW.GLFW_KEY_ESCAPE) {   // 滑出来的那一栏先收
            UiNode layer = layer(root);
            if (layer != null && layer.onEvent != null) {
                var e = com.gaodynasty.gdynworld.api.ui.UiEvent.key(key, mods);
                layer.onEvent.accept(e);
                return e.defaultPrevented();
            }
        }
        return false;
    }

    private static @Nullable UiNode layer(UiNode n) {
        for (int i = n.children.size() - 1; i >= 0; i--) {
            UiNode found = layer(n.children.get(i));
            if (found != null) return found;
        }
        return n.hasClass("layer") ? n : null;
    }

    /** 有文件拖到这里松开。没有控件接是 false。 */
    public boolean drop(List<com.gaodynasty.gdynworld.api.ui.DroppedFile> files, double mx, double my) {
        move(mx, my);
        for (UiNode n = input.hovered(); n != null; n = n.parent) if (n.enabled && n.onFiles != null && n.onFiles.test(files)) return true;
        return false;
    }

    public boolean type(char c, int mods) {
        active = this;
        if (palette) {
            if (c >= 32 && c != 127) query += c;
            picked = 0;
            return true;
        }
        return input.charTyped(c, mods);
    }

    public void close() {
        if (active == this) active = null;
        remember();
        input.clear();
        root.disposeSubtree();
    }
}
