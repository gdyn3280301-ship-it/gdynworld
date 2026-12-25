package com.gaodynasty.gdynworld.internal.nbt;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;

/** 存档里的整数数组一批一批读写，原版一个一个走流。写出来的字节一样。 */
public final class Bulk {
    private static final int CHUNK = 8192;
    private static final VarHandle LONG = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.BIG_ENDIAN), INT = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.BIG_ENDIAN);
    private static final ThreadLocal<byte[]> BYTES = ThreadLocal.withInitial(() -> new byte[CHUNK]);

    private Bulk() {}

    public static void read(DataInput in, long[] to) throws IOException {
        byte[] b = BYTES.get();
        for (int at = 0; at < to.length; ) {
            int n = Math.min(CHUNK / 8, to.length - at);
            in.readFully(b, 0, n * 8);
            for (int i = 0; i < n; i++) to[at + i] = (long) LONG.get(b, i * 8);
            at += n;
        }
    }

    public static void read(DataInput in, int[] to) throws IOException {
        byte[] b = BYTES.get();
        for (int at = 0; at < to.length; ) {
            int n = Math.min(CHUNK / 4, to.length - at);
            in.readFully(b, 0, n * 4);
            for (int i = 0; i < n; i++) to[at + i] = (int) INT.get(b, i * 4);
            at += n;
        }
    }

    public static void write(DataOutput out, long[] from) throws IOException {
        byte[] b = BYTES.get();
        for (int at = 0; at < from.length; ) {
            int n = Math.min(CHUNK / 8, from.length - at);
            for (int i = 0; i < n; i++) LONG.set(b, i * 8, from[at + i]);
            out.write(b, 0, n * 8);
            at += n;
        }
    }

    public static void write(DataOutput out, int[] from) throws IOException {
        byte[] b = BYTES.get();
        for (int at = 0; at < from.length; ) {
            int n = Math.min(CHUNK / 4, from.length - at);
            for (int i = 0; i < n; i++) INT.set(b, i * 4, from[at + i]);
            out.write(b, 0, n * 4);
            at += n;
        }
    }
}
