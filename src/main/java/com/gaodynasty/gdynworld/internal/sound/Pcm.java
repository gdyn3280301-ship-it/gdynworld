package com.gaodynasty.gdynworld.internal.sound;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** 解开的声音：16 位，双声道时左右交错。只算数，不碰游戏。 */
public record Pcm(short[] data, int channels, int rate) {
    public int frames() {
        return data.length / channels;
    }

    public float seconds() {
        return frames() / (float) rate;
    }

    /** 混成单声道：双声道的声音 OpenAL 不分方位。 */
    public Pcm mono() {
        if (channels == 1) return this;
        short[] out = new short[frames()];
        for (int i = 0; i < out.length; i++) {
            int sum = 0;
            for (int c = 0; c < channels; c++) sum += data[i * channels + c];
            out[i] = (short) (sum / channels);
        }
        return new Pcm(out, 1, rate);
    }

    /** 换采样率，线性插值。 */
    public Pcm at(int rate) {
        if (rate == this.rate) return this;
        int n = (int) Math.max(1, (long) frames() * rate / this.rate);
        short[] out = new short[n * channels];
        for (int i = 0; i < n; i++) for (int c = 0; c < channels; c++) out[i * channels + c] = clip(sample((double) i * this.rate / rate, c));
        return new Pcm(out, channels, rate);
    }

    /** 第几帧（可以带小数）的值，出了头尾是 0。 */
    public float sample(double at, int channel) {
        int i = (int) Math.floor(at), n = frames(), c = Math.min(channel, channels - 1);
        if (i < 0 || i >= n) return 0;
        float a = data[i * channels + c], b = i + 1 < n ? data[(i + 1) * channels + c] : a;
        return a + (b - a) * (float) (at - i);
    }

    /** 平均响度统一到 {@code target}（满格的几成），最高点不超过 0.97。 */
    public Pcm normalized(double target) {
        // 只看有声的部分，前后留白不算
        double sum = 0, peak = 1;
        int count = 0, block = Math.max(1, rate / 50) * channels;
        for (int s = 0; s < data.length; s += block) {
            double e = 0;
            int end = Math.min(data.length, s + block);
            for (int i = s; i < end; i++) {
                e += (double) data[i] * data[i];
                peak = Math.max(peak, Math.abs(data[i]));
            }
            if (Math.sqrt(e / (end - s)) < 200) continue;
            sum += e;
            count += end - s;
        }
        if (count == 0) return this;
        double gain = Math.min(target * 32767 / Math.sqrt(sum / count), 0.97 * 32767 / peak);
        short[] out = new short[data.length];
        for (int i = 0; i < out.length; i++) out[i] = clip(data[i] * gain);
        return new Pcm(out, channels, rate);
    }

    /** 掐掉头尾没声的。 */
    public Pcm trimmed() {
        int a = 0, b = frames();
        while (a < b && quiet(a)) a++;
        while (b > a && quiet(b - 1)) b--;
        if (a == b) return this;
        return new Pcm(java.util.Arrays.copyOfRange(data, a * channels, b * channels), channels, rate);
    }

    private boolean quiet(int frame) {
        for (int c = 0; c < channels; c++) if (Math.abs(data[frame * channels + c]) > 60) return false;
        return true;
    }

    /** 首尾叠一段，循环起来听不出接缝。会短掉 {@code seconds}。 */
    public Pcm looped(double seconds) {
        int fade = (int) Math.min(seconds * rate, frames() / 3), n = frames() - fade;
        if (fade < 2) return this;
        short[] out = java.util.Arrays.copyOf(data, n * channels);
        for (int i = 0; i < fade; i++) {
            double k = (i + 0.5) / fade, in = Math.sqrt(k), gone = Math.sqrt(1 - k);
            for (int c = 0; c < channels; c++) out[i * channels + c] = clip(data[i * channels + c] * in + data[(n + i) * channels + c] * gone);
        }
        return new Pcm(out, channels, rate);
    }

    static short clip(double v) {
        return (short) Math.round(Math.clamp(v, -32768, 32767));
    }

    // ---- WAV ----

    /** 读 WAV：8 / 16 / 24 / 32 位整数、32 位小数、IMA ADPCM。 */
    public static Pcm wav(byte[] file) {
        ByteBuffer b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        if (file.length < 44 || b.getInt(0) != 0x46464952 || b.getInt(8) != 0x45564157) throw new IllegalArgumentException("not a WAV file");
        int format = 0, channels = 0, rate = 0, align = 0, bits = 0, at = 12;
        while (at + 8 <= file.length) {
            int id = b.getInt(at), size = Math.min(b.getInt(at + 4) & 0x7FFFFFFF, file.length - at - 8), body = at + 8;
            if (id == 0x20746d66) {
                format = b.getShort(body) & 0xFFFF;
                channels = b.getShort(body + 2);
                rate = b.getInt(body + 4);
                align = b.getShort(body + 12) & 0xFFFF;
                bits = b.getShort(body + 14);
                if (format == 0xFFFE && size >= 26) format = b.getShort(body + 24) & 0xFFFF;
                if (channels < 1 || channels > 8 || rate < 1000 || rate > 384000) throw new IllegalArgumentException("odd WAV header");
            } else if (id == 0x61746164) {
                if (channels == 0) throw new IllegalArgumentException("WAV data before its header");
                if (format == 0x11) return adpcm(b, body, size, channels, rate, align);
                int wide = bits / 8;
                if (wide < 1 || wide > 4 || format != 1 && !(format == 3 && wide == 4)) throw new IllegalArgumentException("WAV encoding " + format + " with " + bits + " bits is not supported");
                short[] out = new short[size / wide / channels * channels];
                for (int i = 0; i < out.length; i++) {
                    int p = body + i * wide;
                    out[i] = switch (wide) {
                        case 1 -> (short) (((file[p] & 0xFF) - 128) << 8);
                        case 2 -> b.getShort(p);
                        case 3 -> (short) (file[p + 2] << 8 | file[p + 1] & 0xFF);
                        default -> format == 3 ? clip(b.getFloat(p) * 32767.0) : (short) (b.getInt(p) >> 16);
                    };
                }
                return new Pcm(out, channels, rate);
            }
            at = body + size + (size & 1);
        }
        throw new IllegalArgumentException("WAV has no sound data");
    }

    private static final int[] STEP = new int[89];
    private static final int[] MOVE = {-1, -1, -1, -1, 2, 4, 6, 8};

    static {
        int[] s = {7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449,
                494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487,
                12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767};
        System.arraycopy(s, 0, STEP, 0, 89);
    }

    private static Pcm adpcm(ByteBuffer b, int from, int size, int channels, int rate, int align) {
        if (channels > 2 || align <= 4 * channels) throw new IllegalArgumentException("odd ADPCM WAV");
        int per = (align - 4 * channels) * 2 / channels + 1, blocks = size / align;
        short[] out = new short[blocks * per * channels];
        for (int k = 0; k < blocks; k++) for (int c = 0; c < channels; c++) {
            int at = from + k * align, value = b.getShort(at + 4 * c), index = Math.clamp(b.get(at + 4 * c + 2), 0, 88), write = (k * per) * channels + c;
            out[write] = (short) value;
            for (int i = 0; i < per - 1; i++) {
                int word = i / 8, in = i % 8;   // 每个声道一次八个
                int code = b.get(at + 4 * channels + word * 4 * channels + 4 * c + in / 2) >> (in % 2 * 4) & 15;
                int step = STEP[index], d = step >> 3;
                if ((code & 1) != 0) d += step >> 2;
                if ((code & 2) != 0) d += step >> 1;
                if ((code & 4) != 0) d += step;
                value = Math.clamp((code & 8) != 0 ? value - d : value + d, -32768, 32767);
                index = Math.clamp(index + MOVE[code & 7], 0, 88);
                out[write + (i + 1) * channels] = (short) value;
            }
        }
        return new Pcm(out, channels, rate);
    }

    /** 不压缩的 16 位 WAV。 */
    public byte[] raw() {
        ByteBuffer b = ByteBuffer.allocate(44 + data.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46464952).putInt(36 + data.length * 2).putInt(0x45564157).putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) channels)
                .putInt(rate).putInt(rate * channels * 2).putShort((short) (channels * 2)).putShort((short) 16).putInt(0x61746164).putInt(data.length * 2);
        for (short v : data) b.putShort(v);
        return b.array();
    }

    /** 写成 IMA ADPCM 的 WAV，四分之一大小。只写单声道。 */
    public byte[] toWav() {
        Pcm m = mono();
        int align = 512, per = (align - 4) * 2 + 1, blocks = (m.data.length + per - 1) / per, size = blocks * align;
        ByteBuffer b = ByteBuffer.allocate(60 + size).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46464952).putInt(52 + size).putInt(0x45564157).putInt(0x20746d66).putInt(20).putShort((short) 0x11).putShort((short) 1).putInt(rate)
                .putInt((int) ((long) rate * align / per)).putShort((short) align).putShort((short) 4).putShort((short) 2).putShort((short) per)
                .putInt(0x74636166).putInt(4).putInt(m.data.length).putInt(0x61746164).putInt(size);
        int index = 0;
        for (int k = 0; k < blocks; k++) {
            int at = k * per, value = m.data[at];
            b.putShort((short) value).put((byte) index).put((byte) 0);
            int hold = 0;
            for (int i = 1; i < per; i++) {
                int want = at + i < m.data.length ? m.data[at + i] : 0, d = want - value, code = 0, step = STEP[index], got = step >> 3;
                if (d < 0) {
                    code = 8;
                    d = -d;
                }
                if (d >= step) {
                    code |= 4;
                    d -= step;
                    got += step;
                }
                if (d >= step >> 1) {
                    code |= 2;
                    d -= step >> 1;
                    got += step >> 1;
                }
                if (d >= step >> 2) {
                    code |= 1;
                    got += step >> 2;
                }
                value = Math.clamp((code & 8) != 0 ? value - got : value + got, -32768, 32767);
                index = Math.clamp(index + MOVE[code & 7], 0, 88);
                if ((i & 1) == 1) hold = code;
                else b.put((byte) (hold | code << 4));
            }
        }
        return b.array();
    }
}
