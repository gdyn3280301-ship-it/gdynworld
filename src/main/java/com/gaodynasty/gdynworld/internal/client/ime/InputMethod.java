package com.gaodynasty.gdynworld.internal.client.ime;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.control.ControlModeScreen;
import com.gaodynasty.gdynworld.internal.client.uikit.UiMemory;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.text.Pinyin;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractCommandBlockEditScreen;
import net.minecraft.network.chat.Style;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * 没有东西在收文字时断开输入法，按键全归游戏；有的时候接上，候选框跟着光标。
 * <p>判断的办法：画光标的地方每帧报一次。这一帧没人报，就是没人在打字，所以关界面、失去焦点都不用另外管。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class InputMethod {
    private enum Mode { OFF, TEXT, COMMAND }

    private static final class Window {
        @Nullable Mode mode;
        boolean focused;
        /** 刚接上时输入法会恢复它自己记的状态，头几帧重复设。 */
        int settle;
        int x = -1, y = -1, h;
        /** 打正文时隔几帧看一眼是中文还是英文。等失去焦点再读，输入法已经收摊了。 */
        int look;
        @Nullable Boolean chinese;
    }

    private static final String MEMORY = "ime.chinese";
    private static final Long2ObjectOpenHashMap<Window> WINDOWS = new Long2ObjectOpenHashMap<>();
    private static final ClassValue<Boolean> TAKES_TEXT = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                Class<?> owner = type.getMethod("charTyped", char.class, int.class).getDeclaringClass();
                return !owner.isInterface() && !Screen.class.isAssignableFrom(owner) && !owner.getName().startsWith("net.minecraft.") && !owner.getName().startsWith("com.gaodynasty.");
            } catch (NoSuchMethodException | LinkageError e) {
                return false;
            }
        }
    };

    /** 这一帧报上来的。没有位置时 {@code h} 是 0。 */
    private static @Nullable Mode seen;
    private static int x, y, h;
    private static boolean swallow, warmed;

    private InputMethod() {}

    // ---- 谁在收文字 ----

    /** 光标画在这里，坐标是 {@code g} 当前的。 */
    public static void typing(GuiGraphics g, float left, float top, float height, boolean command) {
        double s = Minecraft.getInstance().getWindow().getGuiScale();
        var pose = g.pose().last().pose();
        var a = pose.transformPosition(new Vector3f(left, top, 0));
        var b = pose.transformPosition(new Vector3f(left, top + height, 0));
        typing(command, (int) Math.round(a.x * s), (int) Math.round(a.y * s), (int) Math.round((b.y - a.y) * s));
    }

    /** 自动换行的文字，{@code before} 是光标前面的。 */
    public static void typing(GuiGraphics g, Font font, String before, int left, int top, int wrap) {
        var lines = font.getSplitter().splitLines(before, wrap, Style.EMPTY);
        boolean fresh = before.isEmpty() || before.endsWith("\n");
        int row = fresh ? lines.size() : lines.size() - 1;
        typing(g, left + (fresh ? 0 : font.width(lines.getLast().getString())), top + row * font.lineHeight, font.lineHeight, false);
    }

    private static void typing(boolean command, int px, int py, int ph) {
        seen = command ? Mode.COMMAND : Mode.TEXT;
        x = px;
        y = py;
        h = Math.max(1, ph);
    }

    /** 有人在收文字，不知道光标在哪。 */
    public static void typing() { if (seen == null) seen = Mode.TEXT; }

    public static void typing(EditBox box, GuiGraphics g, float left, float top) {
        Screen s = Minecraft.getInstance().screen;
        typing(g, left, top, 9, (s instanceof ChatScreen || s instanceof AbstractCommandBlockEditScreen) && (s instanceof AbstractCommandBlockEditScreen || box.getValue().startsWith("/")));
    }

    /** 界面里最里面那个有焦点的。 */
    private static @Nullable Object focus() {
        Screen s = Minecraft.getInstance().screen;
        if (s instanceof ControlModeScreen c && c.overlay() != null) s = c.overlay();
        GuiEventListener at = s;
        for (int i = 0; i < 16 && at instanceof ContainerEventHandler c && c.getFocused() != null; i++) at = c.getFocused();
        return at;
    }

    // ---- 每帧 ----

    @SubscribeEvent
    static void onFrameStart(RenderFrameEvent.Pre event) {
        seen = null;
        h = 0;
        swallow = false;
        if (!warmed) {
            warmed = true;
            Pinyin.enabled = GdynClientConfig::pinyinSearch;
            Pinyin.fuzzy = GdynClientConfig::pinyinFuzzy;
            if (Minecraft.getInstance().options.languageCode.startsWith("zh")) Util.backgroundExecutor().execute(Pinyin::warm);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onFrameEnd(RenderFrameEvent.Post event) {
        var mc = Minecraft.getInstance();
        Mode want = mc.screen == null ? Mode.OFF : seen;
        if (want == null) want = focus() instanceof GuiEventListener f && (f instanceof EditBox b ? b.canConsumeInput() : TAKES_TEXT.get(f.getClass())) ? Mode.TEXT : Mode.OFF;
        follow(mc.getWindow().getWindow(), want, x, y, h);
    }

    /** 自有界面库的单独窗口，每帧一次。{@code caret} 是左、上、高，界面坐标；没在打字是 null。 */
    public static void window(long glfw, float @Nullable [] caret, float scale) {
        if (caret == null) follow(glfw, Mode.OFF, 0, 0, 0);
        else follow(glfw, Mode.TEXT, Math.round(caret[0] * scale), Math.round(caret[1] * scale), Math.round(caret[2] * scale));
    }

    /** 自有界面库画在游戏窗口里的，每帧一次。 */
    public static void screen(float @Nullable [] caret, float scale) {
        if (caret != null) typing(false, Math.round(caret[0] * scale), Math.round(caret[1] * scale), Math.round(caret[2] * scale));
    }

    /** 窗口关了，句柄以后可能给别的窗口用。 */
    public static void forget(long glfw) { WINDOWS.remove(glfw); }

    private static void follow(long glfw, Mode want, int cx, int cy, int ch) {
        if (!Imm32.works()) return;
        var w = WINDOWS.computeIfAbsent(glfw, k -> new Window());
        if (!GdynClientConfig.imeControl()) {
            if (w.mode == Mode.OFF) Imm32.attach(glfw);
            w.mode = null;
            if (want != Mode.OFF) place(glfw, w, cx, cy, ch);
            return;
        }
        boolean focused = GLFW.glfwGetWindowAttrib(glfw, GLFW.GLFW_FOCUSED) == GLFW.GLFW_TRUE;
        if (focused != w.focused) {
            if (!focused) remember(w);
            w.focused = focused;
            if (focused) {   // 切出去这段时间别的程序可能动过，重来一遍
                if (w.mode == Mode.OFF) Imm32.detach(glfw);
                else if (w.mode != null) Imm32.attach(glfw);
                w.settle = 3;
                w.x = -1;
            }
        }
        if (want != w.mode) {
            remember(w);
            if (want == Mode.OFF) Imm32.detach(glfw);
            else if (w.mode == null || w.mode == Mode.OFF) Imm32.attach(glfw);
            w.mode = want;
            w.settle = 3;
            w.x = -1;
        }
        if (want == Mode.OFF) return;
        if (w.settle > 0) {
            w.settle--;
            if (Imm32.chinese()) Imm32.nativeMode(glfw, want == Mode.TEXT && !"false".equals(UiMemory.get(MEMORY)));
        } else if (focused && want == Mode.TEXT && ++w.look % 8 == 0) w.chinese = Imm32.chinese() ? Imm32.nativeMode(glfw) : null;
        place(glfw, w, cx, cy, ch);
    }

    private static void place(long glfw, Window w, int cx, int cy, int ch) {
        if (ch <= 0 || cx == w.x && cy == w.y && ch == w.h) return;
        w.x = cx;
        w.y = cy;
        w.h = ch;
        Imm32.place(glfw, cx, cy, ch);
    }

    /** 记住打正文时用的是中文还是英文。打命令时的不记，下次命令还是从英文开始。 */
    private static void remember(Window w) {
        if (w.chinese == null) return;
        UiMemory.put(MEMORY, w.chinese ? null : "false");
        w.chinese = null;
        UiMemory.save();
    }

    // ---- 键盘 ----

    private static @Nullable Object before;

    public static void keyBefore() {
        before = focus();
        swallow = false;
    }

    /** 这一下按键打开了界面，或者把焦点移进了输入框：跟着来的那个字不要。 */
    public static void keyAfter() {
        swallow = focus() != before;
        before = null;
    }

    public static boolean swallowed() { return swallow; }

    /** 中文标点下按 / 出来的是顿号。聊天栏还空着时当成要打命令。 */
    public static int slash(int code) {
        return code == '、' && Minecraft.getInstance().screen instanceof ChatScreen && focus() instanceof EditBox b && b.getValue().isEmpty() ? '/' : code;
    }
}
