package com.gaodynasty.gdynworld.internal.client.uikit.window;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFWNativeWin32;

/** 告诉系统输入法光标在哪，候选框就跟着走。只有 Windows 要管，别的系统直接跳过。 */
public final class UiIme {
    private static boolean on = System.getProperty("os.name", "").startsWith("Windows");
    private static long window;
    private static int lastX, lastY;

    private UiIme() {}

    /** {@code caret} 是左、上、高，界面坐标；没在打字是 null。 */
    public static void follow(long glfw, float @Nullable [] caret, float scale) {
        if (!on || caret == null) return;
        int x = Math.round(caret[0] * scale), y = Math.round(caret[1] * scale), h = Math.round(caret[2] * scale);
        if (glfw == window && x == lastX && y == lastY) return;
        window = glfw;
        lastX = x;
        lastY = y;
        try {
            var hwnd = new Pointer(GLFWNativeWin32.glfwGetWin32Window(glfw));
            var context = Function.getFunction("imm32", "ImmGetContext").invokePointer(new Object[]{hwnd});
            if (context == null) return;
            var at = new Memory(32);   // COMPOSITIONFORM，28 字节
            at.clear();
            at.setInt(0, 2);   // CFS_POINT
            at.setInt(4, x);
            at.setInt(8, y);
            Function.getFunction("imm32", "ImmSetCompositionWindow").invokeInt(new Object[]{context, at});
            at.clear();   // CANDIDATEFORM，32 字节
            at.setInt(4, 0x80);   // CFS_EXCLUDE：别盖住这一行
            at.setInt(8, x);
            at.setInt(12, y + h);
            at.setInt(16, x);
            at.setInt(20, y);
            at.setInt(24, x + 2);
            at.setInt(28, y + h);
            Function.getFunction("imm32", "ImmSetCandidateWindow").invokeInt(new Object[]{context, at});
            Function.getFunction("imm32", "ImmReleaseContext").invokeInt(new Object[]{hwnd, context});
        } catch (Throwable t) {
            on = false;
        }
    }
}
