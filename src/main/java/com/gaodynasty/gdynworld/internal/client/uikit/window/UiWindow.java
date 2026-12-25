package com.gaodynasty.gdynworld.internal.client.uikit.window;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.DroppedFile;
import com.gaodynasty.gdynworld.internal.client.ime.InputMethod;
import com.gaodynasty.gdynworld.internal.client.uikit.UiHost;
import com.gaodynasty.gdynworld.internal.client.uikit.UiScreen;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiSurface;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.Callbacks;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWDropCallback;
import org.lwjgl.opengl.GL30C;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 单独的系统窗口，可以拖到别的屏幕。内容在游戏的显卡上下文里画进一张图，再搬到这个窗口，
 * 两边共享贴图，所以字体、物品图标、着色器都不用重新载入。
 */
public final class UiWindow {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final List<UiWindow> OPEN = new ArrayList<>();

    private final long handle;
    private final UiHost host;
    private final UiSurface surface = new UiSurface();
    private final Runnable onClose;
    private int frame;      // 这个窗口自己上下文里的画布，画布不能共享
    private double mx = -1, my = -1;
    private int held = -1;
    private boolean closing;

    /** {@code x,y} 是屏幕坐标，{@code w,h} 是真实像素。开不出来返回 false。 */
    public static boolean open(String title, int x, int y, int w, int h, Consumer<Build> content, Runnable onClose) {
        var main = Minecraft.getInstance().getWindow().getWindow();
        GLFW.glfwDefaultWindowHints();
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.GLFW_TRUE);
        GLFW.glfwWindowHint(GLFW.GLFW_DEPTH_BITS, 0);
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        long made = GLFW.glfwCreateWindow(Math.max(200, w), Math.max(140, h), title, 0, main);
        GLFW.glfwDefaultWindowHints();
        if (made == 0) {
            LOGGER.warn("[UIKit] Could not open a separate window");
            return false;
        }
        GLFW.glfwSetWindowPos(made, x, y);
        GLFW.glfwSetWindowSizeLimits(made, 200, 140, GLFW.GLFW_DONT_CARE, GLFW.GLFW_DONT_CARE);
        OPEN.add(new UiWindow(made, content, onClose));
        // 游戏窗口藏着时（自动测试）也不弹出来
        if (GLFW.glfwGetWindowAttrib(main, GLFW.GLFW_VISIBLE) == GLFW.GLFW_TRUE) GLFW.glfwShowWindow(made);
        return true;
    }

    private UiWindow(long handle, Consumer<Build> content, Runnable onClose) {
        this.handle = handle;
        this.onClose = onClose;
        host = new UiHost(content);
        host.root.inlineStyle.alignItems(com.gaodynasty.gdynworld.api.ui.Style.Align.STRETCH).justifyContent(com.gaodynasty.gdynworld.api.ui.Style.Justify.START);
        GLFW.glfwSetWindowCloseCallback(handle, w -> closing = true);
        GLFW.glfwSetCursorPosCallback(handle, (w, x, y) -> safely(() -> {
            mx = x / scale();
            my = y / scale();
            if (held >= 0) host.drag(mx, my, held);
            else host.move(mx, my);
        }));
        GLFW.glfwSetCursorEnterCallback(handle, (w, in) -> {
            if (!in && held < 0) mx = my = -1;
        });
        GLFW.glfwSetMouseButtonCallback(handle, (w, button, action, mods) -> safely(() -> {
            if (action == GLFW.GLFW_PRESS) {
                if (held < 0) held = button;
                host.press(mx, my, button, mods);
            } else {
                if (held == button) held = -1;
                host.release(mx, my, button, mods);
            }
        }));
        GLFW.glfwSetScrollCallback(handle, (w, dx, dy) -> safely(() -> host.scroll(mx, my, dx, dy, mods())));
        GLFW.glfwSetKeyCallback(handle, (w, key, scan, action, mods) -> safely(() -> {
            if (action != GLFW.GLFW_RELEASE) host.key(key, mods);
        }));
        GLFW.glfwSetCharModsCallback(handle, (w, code, mods) -> safely(() -> {
            for (char c : Character.toChars(code)) host.type(c, mods);
        }));
        GLFW.glfwSetDropCallback(handle, (w, count, names) -> safely(() -> {
            var files = new ArrayList<DroppedFile>();
            for (int i = 0; i < count; i++) files.add(DroppedFile.of(java.nio.file.Path.of(GLFWDropCallback.getName(names, i))));
            double[] x = new double[1], y = new double[1];
            GLFW.glfwGetCursorPos(handle, x, y);
            // 面板是从主界面拖出来的，自己不收就交回去
            if (!files.isEmpty() && !host.drop(files, x[0] / scale(), y[0] / scale()) && Minecraft.getInstance().screen instanceof UiScreen s) s.view().internalFilesDrop(files);
        }));
    }

    private int mods() {
        return (down(GLFW.GLFW_KEY_LEFT_SHIFT) || down(GLFW.GLFW_KEY_RIGHT_SHIFT) ? GLFW.GLFW_MOD_SHIFT : 0) | (down(GLFW.GLFW_KEY_LEFT_CONTROL) || down(GLFW.GLFW_KEY_RIGHT_CONTROL) ? GLFW.GLFW_MOD_CONTROL : 0);
    }

    private boolean down(int key) { return GLFW.glfwGetKey(handle, key) == GLFW.GLFW_PRESS; }

    /** 从系统回调里抛出去会整个闪退。 */
    private void safely(Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            LOGGER.error("[UIKit] Separate window failed", t);
            closing = true;
        }
    }

    private static float scale() { return com.gaodynasty.gdynworld.internal.client.uikit.render.UiCanvas.screenScale(); }

    public static int count() { return OPEN.size(); }
    public static List<UiWindow> all() { return OPEN; }
    public UiHost host() { return host; }
    public UiSurface surface() { return surface; }

    /** 用户点了关闭。 */
    public void requestClose() { closing = true; }

    /** 每帧一次。 */
    public static void drawAll() {
        if (OPEN.isEmpty()) return;
        for (var w : List.copyOf(OPEN)) {
            if (!w.closing) w.safely(w::draw);
            if (!w.closing) continue;
            w.destroy();
            w.onClose.run();
        }
    }

    private void draw() {
        int[] w = new int[1], h = new int[1];
        GLFW.glfwGetFramebufferSize(handle, w, h);
        if (w[0] <= 0 || h[0] <= 0) return;   // 最小化了
        float s = scale();
        host.size(Math.round(w[0] / s), Math.round(h[0] / s));
        surface.draw(w[0], h[0], s, host.theme().color("--surface", 0xFF17181C), g -> host.frame(g, (float) mx, (float) my));
        UiCursor.set(handle, host.cursor());
        InputMethod.window(handle, host.caret(), s);

        GL30C.glFlush();
        long main = GLFW.glfwGetCurrentContext();
        GLFW.glfwMakeContextCurrent(handle);
        try {   // 另一个上下文，状态和游戏的互不影响，直接用原生调用
            if (frame == 0) {
                frame = GL30C.glGenFramebuffers();
                GLFW.glfwSwapInterval(0);   // 只等游戏窗口那一次垂直同步
            }
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, frame);
            GL30C.glFramebufferTexture2D(GL30C.GL_READ_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL30C.GL_TEXTURE_2D, surface.target().getColorTextureId(), 0);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, 0);
            GL30C.glBlitFramebuffer(0, 0, w[0], h[0], 0, 0, w[0], h[0], GL30C.GL_COLOR_BUFFER_BIT, GL30C.GL_NEAREST);
            GLFW.glfwSwapBuffers(handle);
        } finally {
            GLFW.glfwMakeContextCurrent(main);
        }
    }

    private void destroy() {
        OPEN.remove(this);
        host.close();
        surface.close();
        UiCursor.forget(handle);
        InputMethod.forget(handle);
        Callbacks.glfwFreeCallbacks(handle);
        GLFW.glfwDestroyWindow(handle);
    }

    /** 全部关掉，不通知。主界面关了、换世界时用。 */
    public static void closeAll() {
        for (var w : List.copyOf(OPEN)) w.destroy();
    }
}
