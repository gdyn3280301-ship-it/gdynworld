package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.asset.AssetSync;
import com.gaodynasty.gdynworld.internal.sound.SoundNet;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * 音效库（服务端调，附近的玩家听得见）。ID 可以是：
 * <ul>
 *   <li><b>声音事件</b>：脚本包 {@code assets/sounds/名字.sound.json} → {@code 包:sounds/名字}；内置的在资源包 {@code lordera_sounds/} 下。
 *       能带几条采样、几层、参数、总线、同时最多几个。写法见脚本手册「声音」。</li>
 *   <li><b>单个文件</b>：{@code 包:sounds/名字} = {@code assets/sounds/名字.ogg}（或 {@code .wav}）。进服只发清单，第一次要放时客户端才下载，改了文件自动换。</li>
 *   <li><b>原版的声音</b>：{@code minecraft:entity.generic.explode}，模组和资源包 {@code sounds.json} 里的也行。</li>
 * </ul>
 * <pre>{@code
 * Sounds.emit(level, pos, "gdynworld:impact/metal").param("impulse", 12);       // 放一次
 * Sounds.Playing engine = Sounds.attach(car, "local:sounds/engine");             // 一直响，跟着车
 * engine.param("rpm", rpm);                                                      // 每刻调也行，没怎么变的不发
 * engine.stop();
 * }</pre>
 * {@link #at}、{@link #on}、{@link #loop} 是只要音量和音调的简写，音量大于 1 时传得更远（原版规则：16 × 音量 格）。
 */
public final class Sounds {
    private Sounds() {}

    /** 不写 {@link Emit#range} 时，多远以内的玩家会收到。真正多远听得见看声音事件自己的 {@code distance}。 */
    public static final double RANGE = 96;

    /** 放一次，这一刻结束时发出去，所以后面可以接着写参数。 */
    public static final class Emit {
        private static final java.util.List<Emit> READY = new java.util.ArrayList<>();
        private final ServerLevel level;
        private final Vec3 pos;
        private final String id;
        private final int entity, body;
        private final java.util.Map<String, Float> params = new java.util.HashMap<>();
        private float volume = 1, pitch = 1;
        private double range = RANGE;
        private java.util.function.@org.jetbrains.annotations.Nullable Predicate<ServerPlayer> who;

        private Emit(ServerLevel level, Vec3 pos, String id, int entity, int body) {
            this.level = level;
            this.pos = pos;
            this.id = id;
            this.entity = entity;
            this.body = body;
            READY.add(this);
        }

        public Emit param(String name, double value) {
            params.put(name, (float) value);
            return this;
        }

        public Emit volume(double v) {
            volume = (float) v;
            return this;
        }

        public Emit pitch(double v) {
            pitch = (float) v;
            return this;
        }

        /** 多远以内的玩家才发给他。远处也该听见的（大爆炸）写大一点。 */
        public Emit range(double blocks) {
            range = blocks;
            return this;
        }

        /** 只给这些玩家。 */
        public Emit only(java.util.function.Predicate<ServerPlayer> who) {
            this.who = who;
            return this;
        }

        private void send() {
            var p = new SoundNet.Play(0, id, pos, entity, SoundSource.BLOCKS, volume, pitch, false, body, true, java.util.Map.copyOf(params));
            for (ServerPlayer to : level.players()) if (to.position().distanceToSqr(pos) < range * range && (who == null || who.test(to))) SoundNet.to(to, p);
        }

        /** 引擎每刻末尾调。 */
        public static void flush() {
            if (READY.isEmpty()) return;
            var all = java.util.List.copyOf(READY);
            READY.clear();
            all.forEach(Emit::send);
        }
    }

    /** 在一个点放一次。 */
    public static Emit emit(ServerLevel level, Vec3 pos, String id) {
        return new Emit(level, pos, id, -1, -1);
    }

    /** 跟着实体放一次。 */
    public static Emit emit(Entity on, String id) {
        return new Emit((ServerLevel) on.level(), on.position(), id, on.getId(), -1);
    }

    /** 跟着刚体放一次。 */
    public static Emit emit(com.gaodynasty.gdynworld.api.physics.RigidBody on, String id) {
        return new Emit(on.level(), on.position(), id, -1, on.syncId());
    }

    /** 一直响着的。实体、刚体没了自己停。 */
    public record Playing(long handle) {
        /** 改一个参数，可以每刻调。 */
        public Playing param(String name, double value) {
            SoundNet.param(handle, name, (float) value);
            return this;
        }

        public Playing tune(double volume, double pitch) {
            SoundNet.tune(handle, (float) volume, (float) pitch);
            return this;
        }

        public boolean on() {
            return SoundNet.on(handle);
        }

        public void stop() {
            SoundNet.stop(handle);
        }
    }

    /** 跟着实体一直响，直到 {@link Playing#stop}。 */
    public static Playing attach(Entity e, String id) {
        return new Playing(SoundNet.loop((ServerLevel) e.level(), e, id, SoundSource.NEUTRAL, 1, 1, 0, true));
    }

    /** 跟着刚体一直响：引擎、螺旋桨、摩擦。走远了客户端自己不放，回来从该到的地方接着响。 */
    public static Playing attach(com.gaodynasty.gdynworld.api.physics.RigidBody body, String id) {
        return new Playing(SoundNet.loop(body, id, SoundSource.NEUTRAL, 1, 1, true));
    }

    /**
     * 给一个玩家压住一条总线：耳鸣、水下、过场。总线有 {@code world}（下面是 {@code combat creature vehicle physics ambient}）、{@code music ui voice}。
     *
     * @param key 同一个再调一次是改，{@link #release} 用它放开
     * @param to 剩几成响，{@code high} 高频剩几成（越小越闷），都是 0～1
     * @param seconds 多久后自己放开，0 是一直
     */
    public static void hold(ServerPlayer player, String key, String bus, double to, double high, double seconds) {
        SoundNet.bus(player, new SoundNet.Bus(key, bus, (float) to, (float) high, 0.1F, 0.8F, (float) Math.max(0, seconds)));
    }

    public static void release(ServerPlayer player, String key) {
        SoundNet.bus(player, new SoundNet.Bus(key, "world", 1, 1, 0, 0, -1));
    }

    /** 在一个点放一次。 */
    public static void at(ServerLevel level, Vec3 pos, String id, float volume, float pitch) {
        at(level, pos, id, SoundSource.HOSTILE, volume, pitch);
    }

    public static void at(ServerLevel level, Vec3 pos, String id, SoundSource source, float volume, float pitch) {
        if (!external(id)) {
            level.playSound(null, pos.x, pos.y, pos.z, event(id), source, volume, pitch);
            return;
        }
        SoundNet.play(level, new SoundNet.Play(0, id, pos, -1, source, volume, pitch, false, -1, false, java.util.Map.of()), pos, volume);
    }

    /** 跟着实体放一次（声音随它移动）。 */
    public static void on(Entity e, String id, float volume, float pitch) {
        on(e, id, SoundSource.HOSTILE, volume, pitch);
    }

    public static void on(Entity e, String id, SoundSource source, float volume, float pitch) {
        ServerLevel level = (ServerLevel) e.level();
        if (!external(id)) {
            level.playSeededSound(null, e, event(id), source, volume, pitch, level.getRandom().nextLong());
            return;
        }
        SoundNet.play(level, new SoundNet.Play(0, id, e.position(), e.getId(), source, volume, pitch, false, -1, false, java.util.Map.of()), e.position(), volume);
    }

    /** 只给一个玩家放（界面提示音、私人提示）。 */
    public static void to(ServerPlayer player, String id, float volume, float pitch) {
        SoundNet.to(player, new SoundNet.Play(0, id, player.position(), -1, SoundSource.MASTER, volume, pitch, false, -1, false, java.util.Map.of()));
    }

    /** 跟着实体一直循环（{@code seconds} 后停；0 = 直到 {@link #stop} 或实体没了）。后来才看见这个实体的玩家也会听到。返回句柄。 */
    public static long loop(Entity e, String id, float volume, float pitch, double seconds) {
        return SoundNet.loop((ServerLevel) e.level(), e, id, SoundSource.HOSTILE, volume, pitch, seconds, false);
    }

    public static long loop(Entity e, String id, float volume, float pitch) {
        return loop(e, id, volume, pitch, 0);
    }

    /**
     * 跟着刚体一直循环：引擎、螺旋桨、风声。返回句柄，{@link #tune} 随时改音量和音调，{@link #stop} 停，刚体没了自动停。
     * 走远了客户端自己停，回来接着响。音调在 0.5～2 之间。
     */
    public static long loop(com.gaodynasty.gdynworld.api.physics.RigidBody body, String id, float volume, float pitch) {
        return SoundNet.loop(body, id, SoundSource.NEUTRAL, volume, pitch, false);
    }

    /** 改一个循环音效的音量和音调，客户端平滑过渡。可以每刻调：没怎么变的不发。 */
    public static void tune(long handle, float volume, float pitch) {
        SoundNet.tune(handle, volume, pitch);
    }

    /** 停掉一个循环音效。 */
    public static void stop(ServerLevel level, long handle) {
        SoundNet.stop(level, handle);
    }

    /** 是不是外置（脚本包里的，{@code 包ID:路径}）。 */
    public static boolean external(String id) {
        int colon = id.indexOf(':');
        return colon > 0 && AssetSync.external(id.substring(0, colon));
    }

    /** 内置 ID 当作声音事件（没注册过的也行：客户端按 {@code sounds.json} 找）。 */
    public static Holder<SoundEvent> event(String id) {
        ResourceLocation rl = ResourceLocation.parse(id);
        return net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.getHolder(rl)
                .<Holder<SoundEvent>>map(h -> h).orElseGet(() -> Holder.direct(SoundEvent.createVariableRangeEvent(rl)));
    }
}
