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
 * 音效库（服务端调，附近的玩家听得见）。ID 内置和外置写法一样：
 * <ul>
 *   <li><b>内置</b>：任何声音事件 ID（原版 {@code minecraft:entity.generic.explode}、模组和资源包 {@code sounds.json} 里的），
 *       一次性的直接走原版的放音包（别的模组照样能拦截）。</li>
 *   <li><b>外置</b>：{@code local:sounds/名字} = 服务端 {@code gdynworld/packs/local/assets/sounds/名字.ogg}（OGG Vorbis，单声道才有远近和方位，
 *       最大 960 KB）。进服只发清单，第一次要放时客户端才下载，按哈希缓存在本机；改了文件自动换。</li>
 * </ul>
 * 音量大于 1 时传得更远（原版规则：16 × 音量 格）。跟着实体的、循环的返回句柄，{@link #stop} 停；实体没了自动停。
 * <pre>{@code
 * Sounds.at(level, pos, "minecraft:entity.generic.explode", 1.2F, 0.8F);
 * long loop = Sounds.loop(boss, "local:sounds/boss_hum", 1.0F, 1.0F);   // 一直响，跟着 Boss
 * Sounds.stop(level, loop);
 * }</pre>
 */
public final class Sounds {
    private Sounds() {}

    /** 在一个点放一次。 */
    public static void at(ServerLevel level, Vec3 pos, String id, float volume, float pitch) {
        at(level, pos, id, SoundSource.HOSTILE, volume, pitch);
    }

    public static void at(ServerLevel level, Vec3 pos, String id, SoundSource source, float volume, float pitch) {
        if (!external(id)) {
            level.playSound(null, pos.x, pos.y, pos.z, event(id), source, volume, pitch);
            return;
        }
        SoundNet.play(level, new SoundNet.Play(0, id, pos, -1, source, volume, pitch, false, -1), pos, volume);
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
        SoundNet.play(level, new SoundNet.Play(0, id, e.position(), e.getId(), source, volume, pitch, false, -1), e.position(), volume);
    }

    /** 只给一个玩家放（界面提示音、私人提示）。 */
    public static void to(ServerPlayer player, String id, float volume, float pitch) {
        SoundNet.to(player, new SoundNet.Play(0, id, player.position(), -1, SoundSource.MASTER, volume, pitch, false, -1));
    }

    /** 跟着实体一直循环（{@code seconds} 后停；0 = 直到 {@link #stop} 或实体没了）。后来才看见这个实体的玩家也会听到。返回句柄。 */
    public static long loop(Entity e, String id, float volume, float pitch, double seconds) {
        return SoundNet.loop((ServerLevel) e.level(), e, id, SoundSource.HOSTILE, volume, pitch, seconds);
    }

    public static long loop(Entity e, String id, float volume, float pitch) {
        return loop(e, id, volume, pitch, 0);
    }

    /**
     * 跟着刚体一直循环：引擎、螺旋桨、风声。返回句柄，{@link #tune} 随时改音量和音调，{@link #stop} 停，刚体没了自动停。
     * 走远了客户端自己停，回来接着响。音调在 0.5～2 之间。
     */
    public static long loop(com.gaodynasty.gdynworld.api.physics.RigidBody body, String id, float volume, float pitch) {
        return SoundNet.loop(body, id, SoundSource.NEUTRAL, volume, pitch);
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
