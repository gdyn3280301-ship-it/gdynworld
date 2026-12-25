package com.gaodynasty.gdynworld.internal.client.ime;

import com.mojang.logging.LogUtils;
import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFWNativeWin32;

/** Windows 输入法接口，只碰自己窗口的。别的系统和出过错以后什么都不做。都要在开窗口的那个线程上调。 */
public final class Imm32 {
    private static final int NATIVE = 1, DEFAULT_CONTEXT = 0x10, CHINESE = 0x04;
    private static boolean works = System.getProperty("os.name", "").startsWith("Windows");

    private Imm32() {}

    public static boolean works() { return works; }

    private interface Call<T> { T run(Pointer hwnd) throws Throwable; }

    private static <T> T with(long glfw, T fallback, Call<T> call) {
        if (!works) return fallback;
        try {
            var hwnd = new Pointer(GLFWNativeWin32.glfwGetWin32Window(glfw));
            T out = call.run(hwnd);
            return out == null ? fallback : out;
        } catch (Throwable t) {
            works = false;
            LogUtils.getLogger().warn("[IME] Turned off, the input method stays as the system has it", t);
            try {
                imm("ImmAssociateContextEx").invokeInt(new Object[]{new Pointer(GLFWNativeWin32.glfwGetWin32Window(glfw)), null, DEFAULT_CONTEXT});
            } catch (Throwable ignored) {
            }
            return fallback;
        }
    }

    private static Function imm(String name) { return Function.getFunction("imm32", name); }

    /** 有输入法上下文时才做。 */
    private static <T> T inContext(long glfw, T fallback, Call<T> call) {
        return with(glfw, fallback, hwnd -> {
            Pointer context = imm("ImmGetContext").invokePointer(new Object[]{hwnd});
            if (context == null) return fallback;
            try {
                return call.run(context);
            } finally {
                imm("ImmReleaseContext").invokeInt(new Object[]{hwnd, context});
            }
        });
    }

    /** 接上输入法。 */
    static void attach(long glfw) { with(glfw, 0, hwnd -> imm("ImmAssociateContextEx").invokeInt(new Object[]{hwnd, null, DEFAULT_CONTEXT})); }

    /** 断开，按键直接给游戏。拼到一半的扔掉。 */
    static void detach(long glfw) {
        inContext(glfw, 0, context -> imm("ImmNotifyIME").invokeInt(new Object[]{context, 0x15, 0, 4, 0}));
        with(glfw, 0, hwnd -> {
            imm("ImmAssociateContext").invokePointer(new Object[]{hwnd, null});
            return 0;
        });
    }

    /** 这个窗口现在接着输入法。 */
    public static boolean attached(long glfw) { return inContext(glfw, false, context -> true); }

    /** 当前键盘布局是中文的。日文、韩文的切换键意思不一样，不去动它们的状态。 */
    public static boolean chinese() {
        return works && (Function.getFunction("user32", "GetKeyboardLayout").invokeInt(new Object[]{0}) & 0x3FF) == CHINESE;
    }

    /** 中文状态是 true，英文或者输入法关着是 false，读不到是 null。 */
    public static @Nullable Boolean nativeMode(long glfw) {
        return inContext(glfw, null, context -> {
            var mode = new IntByReference();
            var sentence = new IntByReference();
            if (imm("ImmGetOpenStatus").invokeInt(new Object[]{context}) == 0) return false;
            if (imm("ImmGetConversionStatus").invokeInt(new Object[]{context, mode, sentence}) == 0) return null;
            return (mode.getValue() & NATIVE) != 0;
        });
    }

    static void nativeMode(long glfw, boolean on) {
        inContext(glfw, 0, context -> {
            var mode = new IntByReference();
            var sentence = new IntByReference();
            if (imm("ImmGetConversionStatus").invokeInt(new Object[]{context, mode, sentence}) == 0) return 0;
            if (on) imm("ImmSetOpenStatus").invokeInt(new Object[]{context, 1});
            int next = on ? mode.getValue() | NATIVE : mode.getValue() & ~NATIVE;
            return next == mode.getValue() ? 1 : imm("ImmSetConversionStatus").invokeInt(new Object[]{context, next, sentence.getValue()});
        });
    }

    /** 拼音和候选框放到光标那里，窗口里的真实像素。 */
    static void place(long glfw, int x, int y, int h) {
        inContext(glfw, 0, context -> {
            var at = new Memory(32);   // COMPOSITIONFORM，28 字节
            at.clear();
            at.setInt(0, 2);   // CFS_POINT
            at.setInt(4, x);
            at.setInt(8, y);
            imm("ImmSetCompositionWindow").invokeInt(new Object[]{context, at});
            at.clear();   // CANDIDATEFORM，32 字节
            at.setInt(4, 0x80);   // CFS_EXCLUDE：别盖住这一行
            at.setInt(8, x);
            at.setInt(12, y + h);
            at.setInt(16, x);
            at.setInt(20, y);
            at.setInt(24, x + 2);
            at.setInt(28, y + h);
            return imm("ImmSetCandidateWindow").invokeInt(new Object[]{context, at});
        });
    }

    /** 拼音现在放在哪，测试用。 */
    public static int @Nullable [] placed(long glfw) {
        return inContext(glfw, null, context -> {
            var at = new Memory(32);
            at.clear();
            return imm("ImmGetCompositionWindow").invokeInt(new Object[]{context, at}) == 0 ? null : new int[]{at.getInt(4), at.getInt(8)};
        });
    }
}
