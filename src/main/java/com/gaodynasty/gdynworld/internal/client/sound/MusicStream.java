package com.gaodynasty.gdynworld.internal.client.sound;

import com.gaodynasty.gdynworld.internal.sound.MusicDef;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.JOrbisAudioStream;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.BufferUtils;

import javax.sound.sampled.AudioFormat;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 会变的背景音乐：几层乐器同时放，各层跟着参数渐强渐弱；换段落等到这一小节放完。各层在这里混成一路，所以对得上每一个采样。
 * 除了 {@link #param} 和 {@link #section}，都在音频线程上。
 */
final class MusicStream implements AudioStream {
    static final int RATE = 44100;
    /** 一次多少秒，原版排四份：换段落、改参数大约晚这个的四倍。 */
    private static final float CHUNK = 0.2F;

    private final MusicDef def;
    private final Map<String, byte[]> files;
    private final Map<String, Float> params = new ConcurrentHashMap<>();
    private volatile @Nullable String wanted;
    private volatile String playing;
    private Running now;
    private @Nullable Running leaving;
    private volatile boolean done;

    /** 一段正在放的。 */
    private final class Running {
        final MusicDef.Section section;
        final List<Reader> readers = new ArrayList<>();
        final float[] gains;
        long frame;
        /** 渐入渐出，每帧变多少。 */
        float fade, step;

        Running(MusicDef.Section section, float fade, float step) {
            this.section = section;
            this.fade = fade;
            this.step = step;
            gains = new float[section.layers().size()];
            for (int i = 0; i < gains.length; i++) {
                readers.add(new Reader(files.get(section.layers().get(i).sound())));
                gains[i] = section.layers().get(i).volume().at(this::param);
            }
        }

        double param(String name) {
            return params.getOrDefault(name, 0F);
        }

        /** 这一段到头了没有：写了几小节就按小节，没写按第一层多长。 */
        boolean ended() {
            return section.bars() > 0 ? frame >= section.bars() * bar() : readers.isEmpty() || readers.getFirst().ended;
        }

        double bar() {
            return 60.0 / def.bpm() * def.beats() * RATE;
        }

        void mix(float[] out, int from, int n) {
            float smooth = 1 - (float) Math.exp(-n / (RATE * 0.4));
            for (int k = 0; k < gains.length; k++) {
                float to = section.layers().get(k).volume().at(this::param), g = gains[k], dg = (to - g) * smooth / n, f = fade;
                Reader r = readers.get(k);
                for (int i = 0; i < n; i++) {
                    r.next();
                    f = Math.clamp(f + step, 0, 1);
                    float v = g * f;
                    out[(from + i) * 2] += r.left * v;
                    out[(from + i) * 2 + 1] += r.right * v;
                    g += dg;
                }
                gains[k] = g;
            }
            fade = Math.clamp(fade + step * n, 0, 1);
            frame += n;
        }

        void close() {
            readers.forEach(Reader::close);
        }
    }

    /** 一层乐器：边解边给，到头从头再来。 */
    private static final class Reader {
        private final byte[] file;
        private @Nullable JOrbisAudioStream in;
        private com.gaodynasty.gdynworld.internal.sound.@Nullable Pcm whole;
        private int frame;
        private final FloatArrayList ready = new FloatArrayList();
        private int at, channels = 1;
        private double step = 1, part = 1;
        private float l0, r0, l1, r1;
        float left, right;
        boolean ended;

        Reader(byte @Nullable [] file) {
            this.file = file;
            open();
        }

        private void open() {
            close();
            if (file == null) return;
            try {
                if (file.length > 4 && file[0] == 'R' && file[1] == 'I') {
                    if (whole == null) whole = com.gaodynasty.gdynworld.internal.sound.Pcm.wav(file);
                    frame = 0;
                    step = (double) whole.rate() / RATE;
                    return;
                }
                in = new JOrbisAudioStream(new ByteArrayInputStream(file));
                channels = in.getFormat().getChannels();
                step = in.getFormat().getSampleRate() / RATE;
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().warn("Bad music file: {}", e.getMessage());
                in = null;
            }
        }

        void next() {
            part += step;
            while (part >= 1) {
                part -= 1;
                l0 = l1;
                r0 = r1;
                pull();
            }
            left = l0 + (l1 - l0) * (float) part;
            right = r0 + (r1 - r0) * (float) part;
        }

        private void pull() {
            if (whole != null) {
                if (frame >= whole.frames()) {
                    ended = true;
                    frame = 0;
                }
                l1 = whole.sample(frame, 0) / 32768F;
                r1 = whole.sample(frame++, 1) / 32768F;
                return;
            }
            if (at >= ready.size()) {
                ready.clear();
                at = 0;
                try {
                    for (int again = 0; ready.isEmpty() && in != null && again < 2; ) {
                        if (in.readChunk(ready::add)) continue;
                        if (!ready.isEmpty()) break;
                        ended = true;
                        again++;
                        open();
                    }
                } catch (IOException | RuntimeException e) {
                    in = null;
                }
                if (ready.isEmpty()) {
                    l1 = r1 = 0;
                    ended = true;
                    return;
                }
            }
            l1 = ready.getFloat(at);
            r1 = channels > 1 && at + 1 < ready.size() ? ready.getFloat(at + 1) : l1;
            at += channels;
        }

        void close() {
            if (in != null) try {
                in.close();
            } catch (IOException ignored) {}
            in = null;
        }
    }

    MusicStream(MusicDef def, Map<String, byte[]> files, String section, Map<String, Float> params) {
        this.def = def;
        this.files = files;
        def.params().forEach((k, p) -> this.params.put(k, p.start()));
        this.params.putAll(params);
        playing = section;
        now = new Running(def.sections().get(section), 1, 0);
    }

    void param(String name, float value) {
        params.put(name, value);
    }

    /** 换到这一段：等这一小节放完。没有这一段不管。 */
    void section(String name) {
        if (def.sections().containsKey(name)) wanted = name;
    }

    /** 自己放完了。 */
    boolean over() {
        return done;
    }

    String playing() {
        return playing;
    }

    @Override
    public AudioFormat getFormat() {
        return new AudioFormat(RATE, 16, 2, true, false);
    }

    @Override
    public @Nullable ByteBuffer read(int bytes) {
        if (done) return null;
        int n = (int) (RATE * CHUNK);
        float[] mix = new float[n * 2];
        for (int at = 0; at < n && !done; ) {
            // 到换段落的地方先停一下
            double bar = now.bar();
            int left = n - at;
            String to = wanted;
            if (to != null && to.equals(playing)) wanted = null;
            else if (to != null) {
                double next = Math.ceil(now.frame / bar - 1e-6) * bar;
                int until = (int) Math.max(0, Math.round(next - now.frame));
                if (until == 0) {
                    turn(to, def.fade());
                    continue;
                }
                left = Math.min(left, until);
            }
            left = Math.min(left, 256);
            now.mix(mix, at, left);
            if (leaving != null) {
                leaving.mix(mix, at, left);
                if (leaving.fade <= 0) {
                    leaving.close();
                    leaving = null;
                }
            }
            at += left;
            if (now.ended()) {
                String then = now.section.then();
                if (then == null) then = playing;
                if (then.equals("stop")) done = true;
                else if (!then.equals(playing) || now.section.bars() > 0) turn(then, 0.02F);
                else now.readers.getFirst().ended = false;
            }
        }
        ByteBuffer out = BufferUtils.createByteBuffer(n * 4);
        for (float v : mix) out.putShort((short) Math.clamp((int) (v * 32767), -32768, 32767));
        return out.flip();
    }

    private void turn(String to, float seconds) {
        if (leaving != null) leaving.close();
        leaving = now;
        leaving.step = -1 / Math.max(1, seconds * RATE);
        now = new Running(def.sections().get(to), 0, 1 / Math.max(1, seconds * RATE));
        playing = to;
        if (to.equals(wanted)) wanted = null;
    }

    @Override
    public void close() {
        now.close();
        if (leaving != null) leaving.close();
    }
}
