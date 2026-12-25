package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.sound.ClientSounds;
import com.gaodynasty.gdynworld.internal.client.sound.Mixer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

/**
 * 客户端脚本放声音，只有自己听得见。ID 的写法和服务端的 {@link com.gaodynasty.gdynworld.api.script.Sounds} 一样：声音事件、单个文件、原版的都行。
 */
public final class ClientSound {
    private ClientSound() {}

    /** 不分方位的，界面提示用。 */
    public static void play(String id) {
        play(id, 1, 1);
    }

    public static void play(String id, double volume, double pitch) {
        ClientSounds.play(id, null, -1, -1, false, (float) volume, (float) pitch, Map.of());
    }

    /** 在一个点放一次。 */
    public static void at(String id, Vec3 pos, Map<String, Float> params) {
        at(id, pos, 1, params);
    }

    public static void at(String id, Vec3 pos, double volume, Map<String, Float> params) {
        ClientSounds.play(id, pos, -1, -1, false, (float) volume, 1, params);
    }

    /** 一直响着的。 */
    public static final class Loop {
        private final long handle;
        private float volume = 1, pitch = 1;

        private Loop(long handle) {
            this.handle = handle;
        }

        public Loop param(String name, double value) {
            ClientSounds.tune(handle, volume, pitch, Map.of(name, (float) value));
            return this;
        }

        public Loop tune(double volume, double pitch) {
            ClientSounds.tune(handle, this.volume = (float) volume, this.pitch = (float) pitch, Map.of());
            return this;
        }

        public void stop() {
            ClientSounds.stop(handle);
        }
    }

    /** 不分方位地一直响。脚本 {@code close} 里要停掉。 */
    public static Loop loop(String id) {
        return new Loop(ClientSounds.play(id, null, -1, -1, true, 1, 1, Map.of()));
    }

    public static Loop loop(String id, Vec3 pos) {
        return new Loop(ClientSounds.play(id, pos, -1, -1, true, 1, 1, Map.of()));
    }

    /** 跟着实体。实体没了自己停。 */
    public static Loop loop(String id, Entity on) {
        return new Loop(ClientSounds.play(id, null, on.getId(), -1, true, 1, 1, Map.of()));
    }

    /**
     * 压住一条总线：开大招时世界安静一下、残血时发闷。见 {@link com.gaodynasty.gdynworld.api.script.Sounds#hold}。
     *
     * @param to 剩几成响，{@code high} 高频剩几成
     * @param seconds 0 是一直，直到 {@link #release}
     */
    public static void hold(Object key, String bus, double to, double high, double seconds) {
        Mixer.hold(key, bus, (float) to, (float) high, 0.1F, 0.8F, seconds);
    }

    public static void release(Object key) {
        Mixer.release(key);
    }
}
