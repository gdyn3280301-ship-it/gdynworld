package com.gaodynasty.gdynworld.internal.client.sound;

import com.gaodynasty.gdynworld.internal.sound.Pcm;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 把随便一个音频文件弄成游戏里好用的：混成单声道（有方位）、去掉头尾的空白、响度统一、循环的接缝抹平。
 * 电脑上装了 ffmpeg 就什么格式都能读，出 OGG；没装只认 WAV、AIFF、OGG，出压缩过的 WAV。放后台线程跑。
 */
public final class AudioImport {
    /** @param extension {@code .ogg} 或 {@code .wav} */
    public record Result(byte[] data, String extension, float seconds, int channels, int was) {}

    private AudioImport() {}

    /**
     * @param stereo 背景音乐保留双声道
     * @param loop 首尾叠几秒，0 不管
     */
    public static Result convert(Path file, boolean stereo, boolean level, double loop) throws IOException {
        byte[] in = Files.readAllBytes(file);
        Pcm p = read(file, in);
        int was = p.channels();
        if (!stereo) p = p.mono();
        if (p.rate() > 48000) p = p.at(44100);
        p = p.trimmed();
        if (level) p = p.normalized(0.18);
        if (loop > 0) p = p.looped(loop);
        byte[] ogg = ffmpeg(p.raw(), List.of("-i", "-", "-c:a", "libvorbis", "-q:a", "4", "-f", "ogg", "-"));
        if (ogg != null && ogg.length > 0) return new Result(ogg, ".ogg", p.seconds(), p.channels(), was);
        return new Result(p.mono().toWav(), ".wav", p.seconds(), 1, was);
    }

    private static Pcm read(Path file, byte[] in) throws IOException {
        if (in.length > 4 && in[0] == 'O' && in[1] == 'g' && in[2] == 'g') try {
            return Samples.ogg(new ByteArrayInputStream(in));
        } catch (IOException | RuntimeException e) {
            // 里面不是 Vorbis（比如 Opus），交给 ffmpeg
        }
        if (in.length > 44 && in[0] == 'R' && in[1] == 'I') try {
            return Pcm.wav(in);
        } catch (RuntimeException e) {
            // 少见的写法，往下试
        }
        try (AudioInputStream s = AudioSystem.getAudioInputStream(new ByteArrayInputStream(in))) {
            AudioFormat f = s.getFormat();
            AudioFormat to = new AudioFormat(f.getSampleRate(), 16, f.getChannels(), true, false);
            try (AudioInputStream d = AudioSystem.getAudioInputStream(to, s)) {
                byte[] b = d.readAllBytes();
                short[] out = new short[b.length / 2];
                java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out);
                return new Pcm(out, f.getChannels(), (int) f.getSampleRate());
            }
        } catch (Exception e) {
            byte[] wav = ffmpeg(null, List.of("-i", file.toAbsolutePath().toString(), "-c:a", "pcm_s16le", "-f", "wav", "-"));
            if (wav == null) throw new IOException("ffmpeg");
            return Pcm.wav(wav);
        }
    }

    /** 没装、出错都是 null。 */
    private static byte[] ffmpeg(byte[] input, List<String> args) {
        try {
            var all = new java.util.ArrayList<>(List.of("ffmpeg", "-v", "error", "-y"));
            all.addAll(args);
            Process p = new ProcessBuilder(all).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            Thread feed = Thread.ofVirtual().start(() -> {
                try (var o = p.getOutputStream()) {
                    if (input != null) o.write(input);
                } catch (IOException ignored) {}
            });
            byte[] out;
            try (InputStream s = p.getInputStream()) {
                out = s.readAllBytes();
            }
            feed.join();
            return p.waitFor(60, TimeUnit.SECONDS) && p.exitValue() == 0 && out.length > 0 ? out : null;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
