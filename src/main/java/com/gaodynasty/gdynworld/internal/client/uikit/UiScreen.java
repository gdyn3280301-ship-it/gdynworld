package com.gaodynasty.gdynworld.internal.client.uikit;

import com.gaodynasty.gdynworld.api.ui.Cursor;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiCommand;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.internal.client.ime.InputMethod;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiBackdrop;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiCanvas;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiSurface;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;
import com.gaodynasty.gdynworld.internal.client.uikit.window.UiCursor;
import com.gaodynasty.gdynworld.internal.client.uikit.window.UiWindow;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * 游戏里的界面：把原版 {@link Screen} 的尺寸、鼠标、键盘交给 {@link UiHost}。不暂停世界。
 * 脚本热重载时原地换 {@link View}，状态、滚动位置和焦点都留着。
 */
public final class UiScreen extends Screen {
    private View view;
    private final UiHost host;
    private final Runnable onClosed;
    private Runnable embeddedClose;

    /** An embedded view must leave its parent container and menu alive. */
    public static UiScreen embedded(View view, Runnable close) {
        UiScreen child = new UiScreen(view, null);
        child.embeddedClose = java.util.Objects.requireNonNull(close);
        return child;
    }

    @Override public void onClose() {
        if (embeddedClose != null) embeddedClose.run();
        else super.onClose();
    }

    private boolean mounted;
    private float scale = 1f;

    public UiScreen(View view, Runnable onClosed) {
        super(Component.translatable("ui.gdynworld.screen.title"));
        this.view = view;
        this.onClosed = onClosed;
        host = new UiHost(ui -> this.view.internalBuild(ui)).commands(() -> this.view.internalCommands(), () -> this.view.internalHistory());
        host.window(view.getClass().getName(), this::onClose);
        parseSheet();
    }

    public void pushToast(String message, Ui.ToastKind kind) { host.toast(message, kind); }

    public void openContextMenu(List<UiCommand> items, float x, float y) { host.menu(items, x, y); }

    public View view() { return view; }
    public UiNode root() { return host.root; }
    public UiHost host() { return host; }

    public void applyActiveTheme() { host.rebuild(); }

    public void hotSwap(View replacement) {
        if (replacement == null) return;
        if (embeddedClose == null) UiWindow.closeAll();
        replacement.internalMigrateStatesFrom(view);
        if (mounted) view.internalUnmount();
        view = replacement;
        parseSheet();
        if (mounted) view.internalMount(this::onClose);
        host.rebuild();
    }

    private void parseSheet() { host.sheet(UiHost.parse(view)); }

    @Override
    protected void init() {
        if (!mounted) {
            mounted = true;
            view.internalMount(this::onClose);
        }
        resize();
    }

    private void resize() {
        scale = UiCanvas.screenScale();
        var w = minecraft.getWindow();
        host.size(Math.round(w.getWidth() / scale), Math.round(w.getHeight() / scale));
    }

    /** 原版给的鼠标位置换成界面自己的。 */
    private double ui(double v) { return v * minecraft.getWindow().getGuiScale() / scale; }

    private boolean on(java.util.function.BooleanSupplier act) { return UiCanvas.onScreen(scale, act::getAsBoolean); }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (minecraft.level == null) renderPanorama(g, partialTick);
        // 只压暗一点，看得见后面的游戏
        if (!view.internalSeesWorld() || minecraft.level == null) g.fill(0, 0, width, height, host.theme().number("--glass", 0f) > 0 ? 0x18000000 : 0x48000000);
        g.flush();
        var window = minecraft.getWindow();
        if (scale != UiCanvas.screenScale()) resize();
        double mx = minecraft.mouseHandler.xpos() * window.getWidth() / scale / Math.max(1, window.getScreenWidth()), my = minecraft.mouseHandler.ypos() * window.getHeight() / scale / Math.max(1, window.getScreenHeight());
        UiSurface.onScreen(scale, own -> host.frame(own, (float) mx, (float) my));
        UiCursor.set(window.getWindow(), host.cursor());
        InputMethod.screen(host.caret(), scale);
        UiWindow.drawAll();
    }

    private static int mods() { return (hasShiftDown() ? GLFW.GLFW_MOD_SHIFT : 0) | (hasControlDown() ? GLFW.GLFW_MOD_CONTROL : 0) | (hasAltDown() ? GLFW.GLFW_MOD_ALT : 0); }

    @Override
    public void mouseMoved(double mx, double my) {
        on(() -> {
            host.move(ui(mx), ui(my));
            return true;
        });
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_4 && view.internalBack()) return true;
        return on(() -> host.press(ui(mx), ui(my), button, mods()));
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) { return on(() -> host.drag(ui(mx), ui(my), button)); }

    @Override
    public boolean mouseReleased(double mx, double my, int button) { return on(() -> host.release(ui(mx), ui(my), button, mods())); }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) { return on(() -> host.scroll(ui(mx), ui(my), dx, dy, mods())); }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (on(() -> host.key(key, mods))) return true;
        if (key != GLFW.GLFW_KEY_ESCAPE) return false;
        onClose();
        return true;
    }

    @Override
    public boolean charTyped(char c, int mods) { return on(() -> host.type(c, mods)); }

    @Override
    public void tick() {
        if (mounted) view.internalTick();
    }

    @Override
    public void onFilesDrop(List<java.nio.file.Path> files) {
        if (!mounted || files == null || files.isEmpty()) return;
        var all = files.stream().map(com.gaodynasty.gdynworld.api.ui.DroppedFile::of).toList();
        // 拖文件时游戏收不到鼠标移动，位置得现问
        double[] mx = new double[1], my = new double[1];
        var w = minecraft.getWindow();
        GLFW.glfwGetCursorPos(w.getWindow(), mx, my);
        double k = w.getWidth() / (double) Math.max(1, w.getScreenWidth()) / scale;
        on(() -> {
            if (!host.drop(all, mx[0] * k, my[0] * k)) view.internalFilesDrop(all);
            return true;
        });
    }

    @Override
    public void removed() {
        if (embeddedClose == null) UiWindow.closeAll();
        if (mounted) {
            mounted = false;
            view.internalUnmount();
        }
        host.close();
        UiMemory.save();
        UiCursor.set(minecraft.getWindow().getWindow(), Cursor.ARROW);
        UiBackdrop.release();
        if (onClosed != null) onClosed.run();
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
