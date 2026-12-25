package ui;

import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.internal.client.uikit.UiMemory;
import com.gaodynasty.gdynworld.internal.client.uikit.UiScreen;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.client.uikit.debug.BehaviorTreeGraphDemoView;
import com.gaodynasty.gdynworld.internal.client.uikit.debug.NpcParamEditorDemoView;
import com.gaodynasty.gdynworld.internal.client.uikit.debug.UiGalleryView;
import com.gaodynasty.gdynworld.internal.client.uikit.debug.VisualUiEditorView;
import com.gaodynasty.gdynworld.internal.client.uikit.debug.WidgetGalleryView;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;
import com.gaodynasty.gdynworld.internal.client.uikit.window.UiWindow;
import net.minecraft.client.Minecraft;

import java.util.function.Predicate;
import java.util.function.Supplier;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 自有界面库进游戏：每个界面拍照，用真的鼠标键盘入口操作。没开画面时跳过。 */
public class UiTest extends ScriptTest {
    static UiScreen screen() {
        return Minecraft.getInstance().screen instanceof UiScreen s ? s : null;
    }

    static void open(TestSite t, int scale, Supplier<View> view) {
        t.client(() -> {
            com.gaodynasty.gdynworld.internal.client.testing.GlWatch.start();
            var mc = Minecraft.getInstance();
            UiMemory.clear();
            mc.options.guiScale().set(scale);
            mc.resizeDisplay();
            Ui.open(view.get());
        });
    }

    static UiNode find(UiNode n, Predicate<UiNode> want) {
        if (want.test(n)) return n;
        for (UiNode c : n.children) {
            UiNode r = find(c, want);
            if (r != null) return r;
        }
        return null;
    }

    static boolean has(String text) {
        return find(screen().root(), n -> n.text.contains(text)) != null;
    }

    /** 点这个控件的正中间，返回有没有找到。 */
    static boolean click(TestSite t, Predicate<UiNode> want) {
        boolean[] found = {false};
        t.client(() -> {
            UiNode n = screen() == null ? null : find(screen().root(), want);
            if (n == null) return;
            found[0] = true;
            double x = n.box.x + n.box.w / 2, y = n.box.y + n.box.h / 2;
            screen().host().move(x, y);
            screen().host().press(x, y, 0, 0);
            if (screen() != null) screen().host().release(x, y, 0, 0);
        });
        return found[0];
    }

    static boolean click(TestSite t, String text) {
        return click(t, n -> n.text.equals(text));
    }

    static String tr(String key) { return net.minecraft.network.chat.Component.translatable("ui.gdynworld." + key).getString(); }

    /** 标签页、分段按钮里的第几个。 */
    static boolean segment(TestSite t, String type, int index) {
        boolean[] found = {false};
        t.client(() -> {
            UiNode n = find(screen().root(), x -> x.type.equals(type));
            if (n == null) return;
            found[0] = true;
            press(n.box.x + (index + 0.5f) * n.box.w / n.optionLabels.size(), n.box.y + n.box.h / 2);
        });
        return found[0];
    }

    static void press(double x, double y) {
        screen().host().move(x, y);
        screen().host().press(x, y, 0, 0);
        if (screen() != null) screen().host().release(x, y, 0, 0);
    }

    static void drag(TestSite t, double x, double y, double toX, double toY, boolean drop) {
        t.client(() -> {
            screen().host().move(x, y);
            screen().host().press(x, y, 0, 0);
            for (int i = 1; i <= 8; i++) screen().host().drag(x + (toX - x) * i / 8, y + (toY - y) * i / 8, 0);
            if (drop) screen().host().release(toX, toY, 0, 0);
        });
    }

    static void type(TestSite t, String s) {
        t.client(() -> {
            for (char c : s.toCharArray()) screen().charTyped(c, 0);
        });
    }

    /** 有没有控件跑出屏幕。 */
    static String outside() {
        var mc = Minecraft.getInstance();
        int w = Math.round(screen().root().box.w), h = Math.round(screen().root().box.h);
        UiNode n = find(screen().root(), x -> x.box.w > 0 && (x.box.x < -1 || x.box.y < -1 || x.box.x + x.box.w > w + 1) && !x.type.equals("text"));
        return n == null ? "" : n.type + " " + n.classes + " " + n.box + " in " + w + "x" + h;
    }

    @Test(timeout = 3000)
    @Coroutine
    public void gallery(TestSite t) {
        if (t.eye() == null) return;
        open(t, 2, UiGalleryView::new);
        sleep(30);   // 矢量字在后台做
        for (int i = 0; i < 5; i++) {
            segment(t, "tabs", i);
            sleep(6);
            t.screenShot("tab " + i);
        }
        for (int s = 1; s <= 4; s++) {
            open(t, s, UiGalleryView::new);
            sleep(16);
            t.screenShot("scale " + s);
            t.note("scale " + s + " outside", outside());
        }
        String[] themes = {"paper", "vanilla", "glass", "dusk"};
        for (int i = 0; i < 4; i++) {
            String theme = themes[i];
            t.client(() -> Ui.setTheme(theme));
            sleep(4);
            t.screenShot("theme " + theme);
        }
    }

    @Test(timeout = 3000)
    @Coroutine
    public void widgets(TestSite t) {
        if (t.eye() == null) return;
        open(t, 2, WidgetGalleryView::new);
        sleep(20);
        for (int i = 0; i < 5; i++) {
            segment(t, "tabs", i);
            sleep(10);
            t.screenShot("widgets " + i);
        }
        segment(t, "tabs", 2);
        sleep(6);
        t.client(() -> {
            UiNode plot = find(screen().root(), n -> n.type.equals("canvas"));
            screen().host().move(plot.box.x + 90, plot.box.y + 60);
        });
        sleep(3);
        t.screenShot("plot hover");
        segment(t, "tabs", 3);
        sleep(6);
        t.expect("drawer button", click(t, tr("widgets.open_drawer")));
        sleep(12);
        t.screenShot("drawer");
        t.client(() -> screen().keyPressed(256, 0, 0));
        sleep(15);
        t.expect("escape closes the drawer first", screen() != null && find(screen().root(), n -> n.hasClass("drawer")) == null);
        t.expect("clear", click(t, tr("widgets.delete")));
        sleep(6);
        t.screenShot("toast action");
        click(t, n -> n.type.equals("dropdown"));
        type(t, "sa");
        sleep(3);
        t.screenShot("dropdown filter");
        t.client(() -> screen().keyPressed(257, 0, 0));
        sleep(15);
        t.expect("typed to pick", has(net.minecraft.network.chat.Component.translatable("biome.minecraft.savanna").getString()));
        for (String theme : new String[]{"paper", "glass"}) {
            t.client(() -> Ui.setTheme(theme));
            sleep(4);
            t.screenShot("widgets " + theme);
        }
        t.client(() -> Ui.setTheme("dusk"));
        t.client(Ui::close);
    }

    @Test(timeout = 2000)
    @Coroutine
    public void typing(TestSite t) {
        if (t.eye() == null) return;
        open(t, 2, UiGalleryView::new);
        sleep(10);
        click(t, net.minecraft.network.chat.Component.translatable("ui.gdynworld.gallery.primary_btn").getString());
        sleep(3);
        t.expect("button counted", has("×1"));
        click(t, net.minecraft.network.chat.Component.translatable("ui.gdynworld.gallery.toast_btn").getString());
        sleep(3);
        t.screenShot("toast");
        segment(t, "tabs", 1);
        sleep(6);
        t.expect("found text field", click(t, n -> n.type.equals("textfield")));
        type(t, "铁剑 sword");
        sleep(4);
        UiNode field = find(screen().root(), n -> n.type.equals("textfield"));
        t.expect("typed", field != null && field.boundText != null && "铁剑 sword".equals(field.boundText.peek()));
        t.expect("found dropdown", click(t, n -> n.type.equals("dropdown")));
        sleep(6);
        t.screenShot("dropdown");
        t.client(() -> screen().keyPressed(256, 0, 0));   // Esc 先关浮层
        sleep(3);
        t.expect("escape closes the menu first", screen() != null);
        t.client(() -> screen().keyPressed(256, 0, 0));
        sleep(3);
        t.expect("second escape closes the screen", screen() == null);
    }

    @Test(timeout = 2000)
    @Coroutine
    public void editors(TestSite t) {
        if (t.eye() == null) return;
        open(t, 2, NpcParamEditorDemoView::new);
        sleep(16);
        t.screenShot("npc editor");
        t.client(() -> screen().keyPressed(80, 0, 2));
        sleep(4);
        t.screenShot("palette");
        open(t, 2, BehaviorTreeGraphDemoView::new);
        sleep(16);
        t.screenShot("graph");
        open(t, 2, VisualUiEditorView::new);
        sleep(16);
        t.screenShot("visual editor");
        t.expect("palette button", click(t, "+ slider"));
        sleep(6);
        t.screenShot("visual editor added");
    }

    @Test(timeout = 2000)
    @Coroutine
    public void docking(TestSite t) {
        if (t.eye() == null) return;
        open(t, 2, VisualUiEditorView::new);
        sleep(16);
        UiNode line = find(screen().root(), n -> n.hasClass("dock-divider") && n.hasClass("across"));
        float before = line.box.x;
        drag(t, line.box.x + 3, line.box.y + 40, line.box.x + 43, line.box.y + 40, true);
        sleep(4);
        t.expect("divider moved", find(screen().root(), n -> n.hasClass("dock-divider") && n.hasClass("across")).box.x > before + 30);
        UiNode tab = find(screen().root(), n -> n.hasClass("dock-tab") && n.text.equals(tr("editor.palette")));
        UiNode canvas = find(screen().root(), n -> n.hasClass("dock-tab") && n.text.equals(tr("editor.props"))).parent.parent;
        drag(t, tab.box.x + 8, tab.box.y + 8, canvas.box.x + canvas.box.w / 2, canvas.box.y + canvas.box.h - 8, false);
        sleep(4);
        t.screenShot("drop hint");
        t.client(() -> screen().host().release(canvas.box.x + canvas.box.w / 2, canvas.box.y + canvas.box.h - 8, 0, 0));
        sleep(4);
        t.screenShot("moved");
        tab = find(screen().root(), n -> n.hasClass("dock-tab") && n.text.equals(tr("editor.palette")));
        drag(t, tab.box.x + 8, tab.box.y + 8, -80, 60, true);
        sleep(25);   // 第一次开系统窗口慢
        t.expect("own window", UiWindow.count() == 1);
        t.expect("left the dock", find(screen().root(), n -> n.hasClass("dock-tab") && n.text.equals(tr("editor.palette"))) == null);
        t.screenShot("popped out");
        t.client(() -> {
            try (var img = new com.mojang.blaze3d.platform.NativeImage(UiWindow.all().getFirst().surface().target().width, UiWindow.all().getFirst().surface().target().height, false)) {
                com.mojang.blaze3d.systems.RenderSystem.bindTexture(UiWindow.all().getFirst().surface().target().getColorTextureId());
                img.downloadTexture(0, true);
                img.flipY();
                img.writeToFile(new java.io.File(mc().gameDirectory, "ui-window.png"));
            } catch (java.io.IOException e) { throw new RuntimeException(e); }
        });
        t.client(() -> UiWindow.all().getFirst().requestClose());
        sleep(20);
        t.expect("window closed", UiWindow.count() == 0);
        t.expect("back in the dock", find(screen().root(), n -> n.hasClass("dock-tab") && n.text.equals(tr("editor.palette"))) != null);
        t.client(Ui::close);
    }

    static UiNode window() { return find(screen().root(), n -> n.type.equals("window")); }

    /** 窗口：拉边、拉角、拖动、铺满、记住、右上角关闭。从原版的鼠标入口走一遍，看坐标换算对不对。 */
    @Test(timeout = 2000)
    @Coroutine
    public void frame(TestSite t) {
        if (t.eye() == null) return;
        open(t, 0, WidgetGalleryView::new);
        sleep(16);
        t.screenShot("auto scale");
        t.note("room", screen().root().box.w + " x " + screen().root().box.h);
        var b = window().box;
        float x = b.x, y = b.y, w = b.w, h = b.h;
        drag(t, x + w, y + h / 2, x + w + 40, y + h / 2, true);
        sleep(8);
        t.note("window", x + "," + y + " " + w + "x" + h + " -> " + window().box.x + "," + window().box.y + " " + window().box.w + "x" + window().box.h + " set " + window().sizeW);
        t.expect("right edge follows, left stays", Math.abs(window().box.w - w - 40) < 1.5 && Math.abs(window().box.x - x) < 1.5);
        drag(t, x + 1, y + 1, x - 19, y - 14, true);
        sleep(8);
        t.expect("corner", Math.abs(window().box.x - x + 20) < 1.5 && Math.abs(window().box.y - y + 14) < 1.5 && Math.abs(window().box.h - h - 14) < 1.5);
        float bigW = window().box.w, bigH = window().box.h;
        drag(t, window().box.x + 80, window().box.y + 12, window().box.x + 100, window().box.y + 22, true);
        sleep(8);
        t.expect("moved", Math.abs(window().box.x - x) < 1.5);
        float wasX = window().box.x;
        t.client(() -> {
            for (int i = 0; i < 2; i++) press(window().box.x + 80, window().box.y + 12);
        });
        sleep(8);
        t.expect("fills", window().box.w > screen().root().box.w - 2 && window().box.h > screen().root().box.h - 2);
        t.screenShot("filled");
        t.client(() -> press(window().box.x + window().box.w - 6 - 33, window().box.y + 16));
        sleep(8);
        t.expect("back", Math.abs(window().box.w - bigW) < 1.5 && Math.abs(window().box.x - wasX) < 1.5);
        t.client(Ui::close);
        t.client(() -> Ui.open(new WidgetGalleryView()));
        sleep(10);
        t.expect("remembered", Math.abs(window().box.w - bigW) < 1.5 && Math.abs(window().box.h - bigH) < 1.5 && Math.abs(window().box.x - wasX) < 1.5);
        t.client(() -> {   // 原版给的是按原版缩放算的坐标
            double k = screen().width / screen().root().box.w, cx = (window().box.x + window().box.w - 17) * k, cy = (window().box.y + 17) * k;
            var s = screen();
            s.mouseMoved(cx, cy);
            s.mouseClicked(cx, cy, 0);
            s.mouseReleased(cx, cy, 0);
        });
        sleep(8);
        t.expect("closed by the corner button", screen() == null);
        t.client(UiMemory::clear);
    }

    static Minecraft mc() { return Minecraft.getInstance(); }

    /** 四个调试命令都真的能打开界面。 */
    @Test(timeout = 1000)
    @Coroutine
    public void commands(TestSite t) {
        if (t.eye() == null) return;
        for (String name : new String[]{"gallery", "widgets", "editor", "graph"}) {
            t.client(() -> {
                UiMemory.clear();
                mc().setScreen(null);
                mc().player.connection.sendCommand("lordera_client ui " + name);
            });
            sleep(12);
            t.expect("/lordera_client ui " + name, screen() != null);
            t.screenShot("command " + name);
            t.client(Ui::close);
            sleep(3);
        }
    }

    /** 数据在服务端的界面：看门的数、按钮、滑块。 */
    static class Shop extends com.gaodynasty.gdynworld.api.ui.UiSession {
        final com.gaodynasty.gdynworld.api.ui.Synced<Integer> money = synced(5);
        final com.gaodynasty.gdynworld.api.ui.Synced<Double> price = synced(1.0);
        Reason closed;
        boolean near = true;
        Shop() { super("test:shop"); }
        @com.gaodynasty.gdynworld.api.ui.UiAction public void buy(net.minecraft.server.level.ServerPlayer who, int count) { money.set(money.get() - count); }
        @com.gaodynasty.gdynworld.api.ui.UiAction public void price(net.minecraft.server.level.ServerPlayer who, double to) { price.set(Math.min(to, 8)); }
        @Override protected boolean stillValid(net.minecraft.server.level.ServerPlayer who) { return near; }
        @Override protected void onClose(net.minecraft.server.level.ServerPlayer who, Reason reason) { closed = reason; }
    }

    static class ShopView extends View {
        final com.gaodynasty.gdynworld.api.ui.UiLink link;
        final com.gaodynasty.gdynworld.api.ui.UiState<Integer> money;
        final com.gaodynasty.gdynworld.api.ui.UiState<Double> price;
        ShopView(com.gaodynasty.gdynworld.api.ui.UiLink link) {
            this.link = link;
            money = link.value("money", 0);
            price = link.edit("price", "price", 0.0);
        }
        @Override protected void build(com.gaodynasty.gdynworld.api.ui.Build ui) {
            ui.window("shop").width(260).height(180).build(() -> {
                ui.text("money " + money.get());
                ui.text("price " + price.get());
                ui.slider(price, 0, 10, 0.1);
                ui.button("buy", () -> link.send("buy", 2));
            });
        }
    }

    /** 开一个会话，客户端开出来了才算。 */
    static Shop shop(TestSite t) {
        t.client(() -> Ui.session("test:shop", ShopView::new));
        Shop s = new Shop();
        t.expect("session opened", s.open(t.eye()));
        return s;
    }

    @Test(timeout = 2000)
    @Coroutine
    public void session(TestSite t) {
        if (t.eye() == null) return;
        Shop s = shop(t);
        sleep(10);
        t.expect("first values arrive", has("money 5"));
        t.expect("button", click(t, "buy"));
        sleep(6);
        t.expect("server ran it", s.money.get() == 3);
        t.expect("client sees it", has("money 3"));
        t.client(() -> {
            UiNode n = find(screen().root(), x -> x.type.equals("slider"));
            press(n.box.x + n.box.w - 2, n.box.y + n.box.h / 2);
        });
        sleep(10);
        t.expect("server caps the slider at 8", s.price.get() == 8 && has("price 8"));
        t.screenShot("session");
        t.client(Ui::close);
        sleep(6);
        t.expect("closing the view closes the session", s.closed == com.gaodynasty.gdynworld.api.ui.UiSession.Reason.NORMAL);

        s = shop(t);
        sleep(8);
        s.near = false;
        sleep(16);
        t.expect("too far closes both", s.closed == com.gaodynasty.gdynworld.api.ui.UiSession.Reason.TOO_FAR && screen() == null);

        s = shop(t);
        sleep(8);
        var eye = t.eye();
        var home = eye.serverLevel();
        var at = eye.position();
        eye.teleportTo(eye.server.getLevel(net.minecraft.world.level.Level.NETHER), 0, 100, 0, 0, 0);
        sleep(30);
        t.expect("another dimension closes both", s.closed == com.gaodynasty.gdynworld.api.ui.UiSession.Reason.GONE && screen() == null);
        t.eye().teleportTo(home, at.x, at.y, at.z, 0, 0);
        sleep(30);
    }

    @Test(timeout = 2000)
    @Coroutine
    public void leaks(TestSite t) {
        if (t.eye() == null) return;
        var mc = Minecraft.getInstance();
        for (int i = 0; i < 100; i++) {
            open(t, 2, UiGalleryView::new);
            sleep(1);
            t.client(Ui::close);
            sleep(1);
        }
        t.expect("closed", mc.screen == null);
    }

    /** 三套主题各在四种缩放下拍两页，再看浮层的磨砂。 */
    @Test(timeout = 4000)
    @Coroutine
    public void looks(TestSite t) {
        if (t.eye() == null) return;
        for (String theme : new String[]{"dusk", "paper", "vanilla"}) {
            t.client(() -> Ui.setTheme(theme));
            for (int s = 1; s <= 4; s++) {
                open(t, s, UiGalleryView::new);
                sleep(14);
                t.screenShot(theme + " gallery x" + s);
                open(t, s, WidgetGalleryView::new);
                sleep(14);
                t.screenShot(theme + " widgets x" + s);
                t.note(theme + " x" + s + " outside", outside());
            }
        }
        t.client(() -> {
            Ui.setTheme("dusk");
            GdynClientConfig.setUiFrost(80);
        });
        open(t, 2, WidgetGalleryView::new);
        sleep(10);
        segment(t, "tabs", 3);
        sleep(6);
        click(t, n -> n.type.equals("dropdown"));
        sleep(4);
        t.screenShot("frosted menu");
        t.client(() -> {
            GdynClientConfig.setUiFrost(0);
            Ui.close();
        });
    }

    /** 翻页键、中键滚屏、拖滚动条、拖窗口出不了屏、按内容认文件。 */
    @Test(timeout = 1500)
    @Coroutine
    public void feel(TestSite t) throws java.io.IOException {
        if (t.eye() == null) return;
        var text = new com.gaodynasty.gdynworld.api.ui.UiState<>("甲乙丙丁");
        var got = new java.util.ArrayList<String>();
        open(t, 2, () -> new View() {
            @Override protected void build(com.gaodynasty.gdynworld.api.ui.Build ui) {
                ui.window("feel").width(300).height(220).build(() -> {
                    ui.textField(text).widthPercent(100).onFiles(files -> files.getFirst().kind() == com.gaodynasty.gdynworld.api.ui.DroppedFile.Kind.PNG && got.add("field"));
                    ui.scroll().widthPercent(100).grow().build(() -> { for (int i = 0; i < 80; i++) ui.text("row " + i).key(i); });
                });
            }

            @Override protected void onFilesDrop(java.util.List<com.gaodynasty.gdynworld.api.ui.DroppedFile> files) { got.add(files.getFirst().kind().name()); }
        });
        sleep(10);
        UiNode scroll = find(screen().root(), n -> n.type.equals("scroll")), win = find(screen().root(), n -> n.type.equals("window"));
        t.client(() -> screen().host().move(scroll.box.x + 20, scroll.box.y + 20));
        t.client(() -> screen().keyPressed(267, 0, 0));
        sleep(12);
        float page = scroll.scrollY;
        t.expect("page down", page > 60);
        t.client(() -> screen().keyPressed(269, 0, 0));
        sleep(12);
        t.expect("end", Math.abs(scroll.scrollY - scroll.maxScrollY()) < 1);
        t.client(() -> screen().keyPressed(268, 0, 0));
        sleep(12);
        t.expect("home", scroll.scrollY < 1);
        t.client(() -> {
            var h = screen().host();
            h.press(scroll.box.x + 20, scroll.box.y + 30, 2, 0);
            h.release(scroll.box.x + 20, scroll.box.y + 30, 2, 0);
            h.move(scroll.box.x + 20, scroll.box.y + 90);
        });
        sleep(20);
        t.expect("middle button keeps scrolling", scroll.scrollY > 20);
        t.screenShot("auto scroll");
        t.client(() -> {
            var h = screen().host();
            h.press(5, 5, 0, 0);   // 点一下就停
            h.release(5, 5, 0, 0);
            float x = scroll.box.x + scroll.box.w - 3, y = scroll.box.y + 4;
            h.press(x, y, 0, 0);
            h.drag(x, scroll.box.y + scroll.box.h, 0);
            h.release(x, scroll.box.y + scroll.box.h, 0, 0);
        });
        sleep(4);
        t.expect("dragging the bar", scroll.scrollY > scroll.maxScrollY() * 0.8);
        t.client(() -> {
            var h = screen().host();
            h.press(win.box.x + 60, win.box.y + 12, 0, 0);
            h.drag(win.box.x + 80, win.box.y + 12, 0);
            h.drag(5000, 5000, 0);
            h.release(5000, 5000, 0, 0);
        });
        sleep(4);
        t.expect("window stays on screen", win.box.x + win.box.w <= screen().root().box.w + 1 && win.box.y + win.box.h <= screen().root().box.h + 1);
        var file = java.nio.file.Files.createTempFile("lordera", ".png");
        java.nio.file.Files.writeString(file, "{\"not\": \"a picture\"}");
        var real = java.nio.file.Files.createTempFile("lordera", ".txt");
        java.nio.file.Files.write(real, new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0});
        var json = com.gaodynasty.gdynworld.api.ui.DroppedFile.of(file);
        var png = com.gaodynasty.gdynworld.api.ui.DroppedFile.of(real);
        t.expect("kind by content", json.kind() == com.gaodynasty.gdynworld.api.ui.DroppedFile.Kind.JSON && png.kind() == com.gaodynasty.gdynworld.api.ui.DroppedFile.Kind.PNG);
        UiNode field = find(screen().root(), n -> n.type.equals("textfield"));
        t.client(() -> {
            var h = screen().host();
            t.expect("the control takes a picture", h.drop(java.util.List.of(png), field.box.x + 5, field.box.y + 5));
            t.expect("and leaves the rest", !h.drop(java.util.List.of(json), field.box.x + 5, field.box.y + 5));
        });
        t.expect("handled once", got.equals(java.util.List.of("field")));
        java.nio.file.Files.delete(file);
        java.nio.file.Files.delete(real);
        t.client(Ui::close);
    }

    /** 静止的界面每帧花多少，只记不判。顺带查设置里选的主题会生效。 */
    @Test(timeout = 2000)
    @Coroutine
    public void cost(TestSite t) {
        if (t.eye() == null) return;
        t.client(() -> GdynClientConfig.setUiTheme(GdynClientConfig.UiTheme.GLASS));
        t.expect("chosen theme", Ui.theme().equals("glass"));
        for (String theme : new String[]{"glass", "dusk"}) {
            t.client(() -> GdynClientConfig.setUiTheme(theme.equals("glass") ? GdynClientConfig.UiTheme.GLASS : GdynClientConfig.UiTheme.DUSK));
            for (int page = 0; page < 4; page++) {
                open(t, 2, WidgetGalleryView::new);
                sleep(5);
                segment(t, "tabs", page);
                sleep(15);
                float[] ms = new float[21];
                for (int i = 0; i < ms.length; i++) {
                    ms[i] = screen().host().frameMs();
                    sleep(1);
                }
                java.util.Arrays.sort(ms);
                t.note(theme + " page " + page + " median ms", ms[10]);
                t.note(theme + " page " + page + " draws", screen().host().draws());
                t.client(Ui::close);
            }
        }
    }
}
