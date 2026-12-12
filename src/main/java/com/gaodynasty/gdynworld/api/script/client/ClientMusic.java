package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.sound.ClientSounds;

/**
 * 客户端脚本放背景音乐（音乐音量控制，不分方位，循环）：内置声音事件 ID 或外置 {@code server:sounds/x}（第一次放时下载）。
 * 放着的时候原版音乐不插进来，停了以后原版照常。同一时间一首，换歌时旧的淡出。
 */
public final class ClientMusic {
    private ClientMusic() {}

    public static void play(String id, float volume, int fadeTicks) {
        ClientSounds.music(id, volume, fadeTicks);
    }

    public static void stop(int fadeTicks) {
        ClientSounds.stopMusic(fadeTicks);
    }

    public static boolean playing() {
        return ClientSounds.musicPlaying();
    }
}
