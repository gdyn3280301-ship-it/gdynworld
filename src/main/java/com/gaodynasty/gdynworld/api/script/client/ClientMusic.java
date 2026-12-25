package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.sound.ClientSounds;

/**
 * 客户端脚本放背景音乐（音乐音量控制，不分方位，循环）：内置声音事件 ID 或外置 {@code local:sounds/x}（第一次放时下载）。
 * 也可以是写了 {@code "music"} 的声音事件：几层乐器一起放、分几段，写法见脚本手册「声音」。
 * 放着的时候原版音乐不插进来，停了以后原版照常。同一时间一首，换歌时旧的淡出。
 */
public final class ClientMusic {
    private ClientMusic() {}

    public static void play(String id, float volume, int fadeTicks) {
        ClientSounds.music(id, volume, fadeTicks);
    }

    /** 改一个参数（分层的音乐按它渐强渐弱），比如战况多激烈。 */
    public static void param(String name, double value) {
        ClientSounds.musicParam(name, (float) value);
    }

    /** 换到这一段，等这一小节放完才换。 */
    public static void section(String name) {
        ClientSounds.musicSection(name);
    }

    /** 正在放哪一段，没在放是 null。 */
    public static @org.jetbrains.annotations.Nullable String section() {
        return ClientSounds.musicSection();
    }

    public static void stop(int fadeTicks) {
        ClientSounds.stopMusic(fadeTicks);
    }

    public static boolean playing() {
        return ClientSounds.musicPlaying();
    }
}
