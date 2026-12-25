package com.gaodynasty.gdynworld.internal.physics.solver;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;

/** 只给实验用：把同色的一段块交给 kernel.dll。-Dmode=copy 走 FFM 加拷贝，-Dmode=direct 走 JNI 借数组，别的不用它。 */
final class Native {
    static final boolean COPY = "copy".equals(System.getProperty("mode")), ON = COPY || "direct".equals(System.getProperty("mode"));
    private static final MethodHandle CALL;
    /** 这一步拷贝花了多久。 */
    static long copied;

    static {
        MethodHandle call = null;
        if (ON) {
            Path dll = Path.of(System.getProperty("dll")).toAbsolutePath();
            System.load(dll.toString());
            if (COPY) {
                var I = ValueLayout.JAVA_INT;
                var A = ValueLayout.ADDRESS;
                call = Linker.nativeLinker().downcallHandle(SymbolLookup.libraryLookup(dll, Arena.global()).find("solve_batch").orElseThrow(),
                        FunctionDescriptor.ofVoid(A, A, I, I, A, A, ValueLayout.JAVA_FLOAT, I), Linker.Option.isTrivial());
            }
        }
        CALL = call;
    }

    private static native void batch(float[] c, int[] body, int from, int n, float[] vel, float[] dlt, float invH, int mode);

    private static MemorySegment c = MemorySegment.NULL, body = MemorySegment.NULL, vel = MemorySegment.NULL, dlt = MemorySegment.NULL;

    private static MemorySegment fit(MemorySegment s, long bytes) {
        return s.byteSize() >= bytes ? s : Arena.ofAuto().allocate(bytes * 3 / 2, 64);
    }

    private static void in(Object from, MemorySegment to, int n) {
        if (from instanceof float[] f) MemorySegment.copy(f, 0, to, ValueLayout.JAVA_FLOAT, 0, n);
        else MemorySegment.copy((int[]) from, 0, to, ValueLayout.JAVA_INT, 0, n);
    }

    /** 这一步开始：接触块整批拷进去。 */
    static void begin(float[] blocks, int[] ids, int count, int bodies) {
        copied = 0;
        if (!COPY) return;
        long t = System.nanoTime();
        c = fit(c, count * 4L * Kernel.SIZE);
        body = fit(body, count * 64L);
        vel = fit(vel, bodies * 32L);
        dlt = fit(dlt, bodies * 32L);
        in(blocks, c, count * Kernel.SIZE);
        in(ids, body, count * 16);
        copied += System.nanoTime() - t;
    }

    static void end(float[] blocks, int count) {
        if (!COPY) return;
        long t = System.nanoTime();
        MemorySegment.copy(c, ValueLayout.JAVA_FLOAT, 0, blocks, 0, count * Kernel.SIZE);
        copied += System.nanoTime() - t;
    }

    /** 轮到 C++ 之前、之后：速度和位移 Java 那边也要改，来回拷。 */
    static void to(float[] v, float[] d, int bodies) {
        if (!COPY) return;
        long t = System.nanoTime();
        in(v, vel, bodies * 8);
        in(d, dlt, bodies * 8);
        copied += System.nanoTime() - t;
    }

    static void back(float[] v, int bodies) {
        if (!COPY) return;
        long t = System.nanoTime();
        MemorySegment.copy(vel, ValueLayout.JAVA_FLOAT, 0, v, 0, bodies * 8);
        copied += System.nanoTime() - t;
    }

    static void run(float[] blocks, int[] ids, int from, int n, float[] v, float[] d, float invH, int mode) {
        if (!COPY) {
            batch(blocks, ids, from, n, v, d, invH, mode);
            return;
        }
        try {
            CALL.invokeExact(c, body, from, n, vel, dlt, invH, mode);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }
}
