package com.gaodynasty.gdynworld.internal.far;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * 服务端给客户端的一块远景：64×64 格，一格边长 {@code 1 << level} 方块。只有方块和群系编号，颜色由客户端按自己的资源包算。
 */
public final class FarData {
    public static final int SIZE = 64, CELLS = SIZE * SIZE;
    private static final int MOST = 1 << 22;

    public final int[][] cells = new int[CELLS][];
    public final int[] biomes = new int[CELLS];

    /** 同一种数放一起，再压。 */
    public byte[] write() {
        var b = new FriendlyByteBuf(Unpooled.buffer(1 << 15));
        for (int[] c : cells) b.writeByte(c == null ? 255 : c.length / FarScan.INTS);
        int last = 0;
        for (int i = 0; i < CELLS; i++) if (cells[i] != null) {
            b.writeVarInt(biomes[i] - last << 1 ^ biomes[i] - last >> 31);
            last = biomes[i];
        }
        for (int k = 0; k < FarScan.INTS; k++) {
            last = 0;
            for (int[] c : cells) if (c != null) for (int i = k; i < c.length; i += FarScan.INTS) {
                int d = c[i] - last;
                b.writeVarInt(d << 1 ^ d >> 31);
                last = c[i];
            }
        }
        byte[] raw = new byte[b.readableBytes()];
        b.readBytes(raw);
        b.release();
        var deflater = new Deflater(6);
        try {
            deflater.setInput(raw);
            deflater.finish();
            var out = new ByteArrayOutputStream(raw.length / 4 + 64);
            byte[] part = new byte[8192];
            while (!deflater.finished()) out.write(part, 0, deflater.deflate(part));
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    public static @Nullable FarData read(byte[] packed) {
        var inflater = new Inflater();
        try {
            inflater.setInput(packed);
            var out = new ByteArrayOutputStream(packed.length * 4);
            byte[] part = new byte[8192];
            while (!inflater.finished()) {
                int n = inflater.inflate(part);
                if (n == 0 || out.size() > MOST) return null;
                out.write(part, 0, n);
            }
            var b = new FriendlyByteBuf(Unpooled.wrappedBuffer(out.toByteArray()));
            var d = new FarData();
            for (int i = 0; i < CELLS; i++) {
                int n = b.readUnsignedByte();
                if (n != 255) d.cells[i] = new int[n * FarScan.INTS];
            }
            int last = 0;
            for (int i = 0; i < CELLS; i++) if (d.cells[i] != null) {
                int v = b.readVarInt();
                d.biomes[i] = last += v >>> 1 ^ -(v & 1);
            }
            for (int k = 0; k < FarScan.INTS; k++) {
                last = 0;
                for (int[] c : d.cells) if (c != null) for (int i = k; i < c.length; i += FarScan.INTS) {
                    int v = b.readVarInt();
                    c[i] = last += v >>> 1 ^ -(v & 1);
                }
            }
            return d;
        } catch (java.util.zip.DataFormatException | RuntimeException e) {
            return null;
        } finally {
            inflater.end();
        }
    }
}
