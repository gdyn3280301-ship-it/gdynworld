package com.gaodynasty.gdynworld.internal.client.sound;

import com.gaodynasty.gdynworld.internal.sound.Pcm;
import net.minecraft.client.sounds.AudioStream;
import org.lwjgl.BufferUtils;

import javax.sound.sampled.AudioFormat;
import java.nio.ByteBuffer;
import java.util.Random;
import java.util.function.DoubleSupplier;

/** 颗粒合成：一直从采样的某个位置附近取一小片，两片两片叠着放。位置跟着转速走，音色像真的在加速，不会变成尖细的。 */
final class GrainStream implements AudioStream {
    /** 一次给多少秒：原版排四份，太长了跟不上油门。 */
    private static final float CHUNK = 0.05F;
    private final Pcm pcm;
    private final int size;
    private final DoubleSupplier at;
    private final Random random = new Random();
    private final double[] from = new double[2];
    private long frame;
    private double shown = -1;

    GrainStream(Pcm pcm, float size, DoubleSupplier at) {
        this.pcm = pcm;
        this.size = Math.max(64, Math.min(pcm.frames() / 4, (int) (size * pcm.rate()))) & ~1;
        this.at = at;
    }

    @Override
    public AudioFormat getFormat() {
        return new AudioFormat(pcm.rate(), 16, 1, true, false);
    }

    @Override
    public ByteBuffer read(int bytes) {
        int n = (int) (pcm.rate() * CHUNK), half = size / 2;
        double want = Math.clamp(at.getAsDouble(), 0, 1);
        if (shown < 0) shown = want;
        ByteBuffer out = BufferUtils.createByteBuffer(n * 2);
        for (int i = 0; i < n; i++, frame++) {
            shown += (want - shown) * 0.0004;
            float v = 0;
            for (int g = 0; g < 2; g++) {
                int in = (int) ((frame + g * half) % size);
                if (in == 0 || frame == 0) from[g] = shown * (pcm.frames() - size - 1) + (random.nextDouble() - 0.5) * size * 0.5;
                double w = Math.sin(Math.PI * in / size);
                v += (float) (w * w) * pcm.sample(Math.clamp(from[g], 0, pcm.frames() - size - 1) + in, 0);
            }
            out.putShort((short) Math.clamp((int) v, -32768, 32767));
        }
        return out.flip();
    }

    @Override
    public void close() {}
}
