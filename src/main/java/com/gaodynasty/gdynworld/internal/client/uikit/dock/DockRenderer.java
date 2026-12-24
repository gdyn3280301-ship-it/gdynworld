package com.gaodynasty.gdynworld.internal.client.uikit.dock;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Cursor;
import com.gaodynasty.gdynworld.api.ui.Dock;
import com.gaodynasty.gdynworld.api.ui.Drag;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.internal.client.uikit.UiMemory;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiCanvas;
import com.gaodynasty.gdynworld.internal.client.uikit.window.UiWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * 画停靠布局。分隔线能拖；标签能拖到别的面板里或边上，拖到空白处或游戏窗口外面就变成单独的系统窗口，关掉那个窗口又停回来。
 */
public final class DockRenderer {
    private static final float DIVIDER = 6f;

    private DockRenderer() {}

    public static void render(Build ui, Dock dock, UiState<Integer> revision) {
        revision.get();
        if (dock.name() != null) {
            if (dock.firstTime()) dock.restoreLayout(UiMemory.get("dock." + dock.name()));
            else if (UiWindow.count() == 0) UiMemory.put("dock." + dock.name(), dock.serializeLayout());
        }
        String max = dock.maximizedPanelId();
        if (max != null && dock.panel(max) != null) {
            pane(ui, dock, new Dock.TabGroup(max), revision, "max", true);
            return;
        }
        node(ui, dock, dock.root(), revision, "root");
    }

    private static void changed(UiState<Integer> rev) { rev.update(v -> v + 1); }

    private static void node(Build ui, Dock dock, Dock.Node node, UiState<Integer> rev, String path) {
        if (!(node instanceof Dock.SplitNode split)) {
            pane(ui, dock, (Dock.TabGroup) node, rev, path, false);
            return;
        }
        boolean across = split.axis == Dock.Axis.HORIZONTAL;
        var box = (across ? ui.row() : ui.column()).key(path).widthPercent(100).heightPercent(100).gap(0);
        box.build(() -> {
            part(ui, across, split.ratio, () -> node(ui, dock, split.first, rev, path + ".0"));
            var line = ui.box().key(path + ".line").cls("dock-divider").cls(across ? "across" : "down").cursor(across ? Cursor.RESIZE_X : Cursor.RESIZE_Y)
                    .onDoubleClick(() -> {
                        split.ratio = split.usual;
                        changed(rev);
                    })
                    .onDrag(d -> {
                        var a = d.around();
                        split.ratio = Math.clamp(across ? (d.x() - a.x()) / Math.max(1, a.w()) : (d.y() - a.y()) / Math.max(1, a.h()), 0.08f, 0.92f);
                        changed(rev);
                    });
            line.style(s -> {
                s.shrink(0f);
                s.radius(3f);
            });
            if (across) line.width(DIVIDER).heightPercent(100); else line.height(DIVIDER).widthPercent(100);
            part(ui, across, 1f - split.ratio, () -> node(ui, dock, split.second, rev, path + ".1"));
        });
    }

    private static void part(Build ui, boolean across, float share, Runnable inside) {
        var c = ui.column().style(s -> s.basis(Style.Length.px(0)).overflow(Style.Overflow.HIDDEN)).grow(share);
        if (across) c.heightPercent(100); else c.widthPercent(100);
        c.build(inside);
    }

    private static void pane(Build ui, Dock dock, Dock.TabGroup group, UiState<Integer> rev, String path, boolean max) {
        String shown = group.activePanelId();
        ui.column().key(path).cls("dock-pane").widthPercent(100).heightPercent(100).tag(group).style(s -> s.overflow(Style.Overflow.HIDDEN)).build(() -> {
            ui.row().cls("dock-header").widthPercent(100).height(24).gap(2).padding(3, 2).center().build(() -> {
                for (int i = 0; i < group.panelIds.size(); i++) {
                    int index = i;
                    String id = group.panelIds.get(i);
                    var def = dock.panel(id);
                    var tab = ui.button(def != null ? def.title() : id, () -> {
                        group.activeIndex = index;
                        changed(rev);
                    }).key("tab:" + id).height(20).cls("dock-tab").onDoubleClick(() -> {
                        dock.toggleMaximize(id);
                        changed(rev);
                    });
                    if (id.equals(shown)) tab.cls("on");
                    if (!max) tab.onDrag(d -> drag(dock, id, d, rev));
                }
                ui.spacer().onDoubleClick(() -> {
                    dock.toggleMaximize(shown);
                    changed(rev);
                });
                if (!max && !shown.isEmpty()) ui.iconButton("window", () -> popOut(dock, shown, rev, 60, 60, 320, 240)).cls("quiet").width(18).height(18).tooltip(tr("ui.gdynworld.dock.window"));
                if (!shown.isEmpty()) ui.iconButton(max ? "collapse" : "expand", () -> {
                    dock.toggleMaximize(shown);
                    changed(rev);
                }).cls("quiet").width(18).height(18).tooltip(tr(max ? "ui.gdynworld.dock.restore" : "ui.gdynworld.dock.maximize"));
            });
            ui.divider();
            var def = dock.panel(shown);
            if (def != null && def.content() != null) ui.column().key("in:" + shown).widthPercent(100).grow().style(s -> s.basis(Style.Length.px(0)).overflow(Style.Overflow.HIDDEN)).build(() -> def.content().accept(ui));
            var hint = dock.hint();
            if (hint != null && hint.group() == group) ui.box().cls("dock-hint").style(s -> {
                s.position(Style.Position.ABSOLUTE);
                boolean x = hint.side() == Dock.Side.LEFT || hint.side() == Dock.Side.RIGHT, y = hint.side() == Dock.Side.TOP || hint.side() == Dock.Side.BOTTOM;
                s.width(Style.Length.percent(x ? 50 : 100)).height(Style.Length.percent(y ? 50 : 100));
                s.left = Style.Length.percent(hint.side() == Dock.Side.RIGHT ? 50 : 0);
                s.top = Style.Length.percent(hint.side() == Dock.Side.BOTTOM ? 50 : 0);
            });
        });
    }

    private static String tr(String key) { return Component.translatable(key).getString(); }

    private static void drag(Dock dock, String id, Drag d, UiState<Integer> rev) {
        Dock.Hint hint = null;
        if (d.target() instanceof Dock.TabGroup group && d.over() != null) {
            float u = (d.x() - d.over().x()) / Math.max(1, d.over().w()), v = (d.y() - d.over().y()) / Math.max(1, d.over().h());
            float near = Math.min(Math.min(u, 1 - u), Math.min(v, 1 - v));
            hint = new Dock.Hint(group, near > 0.25f || d.y() < d.over().y() + 24 ? Dock.Side.CENTER : near == u ? Dock.Side.LEFT : near == 1 - u ? Dock.Side.RIGHT : near == v ? Dock.Side.TOP : Dock.Side.BOTTOM);
        }
        if (d.phase() != Drag.Phase.END) {
            if (hint == null ? dock.hint() != null : !hint.equals(dock.hint())) {
                dock.hint(hint);
                changed(rev);
            }
            return;
        }
        dock.hint(null);
        if (hint != null) dock.move(id, hint.group(), hint.side());
        else popOut(dock, id, rev, d.x() - 40, d.y() - 10, Math.max(240, d.around().w()), 260);
        changed(rev);
    }

    /** 变成单独的系统窗口。位置和大小是界面坐标。 */
    private static void popOut(Dock dock, String id, UiState<Integer> rev, float x, float y, float w, float h) {
        var def = dock.panel(id);
        if (def == null || def.content() == null) return;
        var game = Minecraft.getInstance().getWindow();
        float s = UiCanvas.screenScale();
        int[] gx = new int[1], gy = new int[1];
        GLFW.glfwGetWindowPos(game.getWindow(), gx, gy);
        var back = dock.take(id);
        if (!UiWindow.open(def.title(), gx[0] + Math.round(x * s), gy[0] + Math.round(y * s), Math.round(w * s), Math.round(h * s), ui -> {
            rev.get();
            ui.column().cls("dock-pane").widthPercent(100).heightPercent(100).build(() -> def.content().accept(ui));
        }, () -> {
            back.run();
            changed(rev);
        })) back.run();
        changed(rev);
    }
}
