package com.gaodynasty.gdynworld.internal.client.sound;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import com.gaodynasty.gdynworld.internal.client.physics.ClientBodies;
import com.gaodynasty.gdynworld.internal.client.physics.ClientRiders;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 声音怎么传到耳朵里，原版和模组放的都算：
 * <ul>
 *   <li><b>混响</b>：耳朵周围轮流打射线，按空腔多大、漏多少、墙吸不吸音（方块标签 {@code gdynworld:sound_soft / sound_hard}）估回声多长多响；</li>
 *   <li><b>遮挡</b>：声源到耳朵隔着几格东西就闷几分，绕得过去的闷得少；水里水外隔着水面也闷；</li>
 *   <li><b>多普勒</b>：声源和耳朵各动多快交给 OpenAL，迎面来的尖、远去的低。在动的东西上放的一次性声音跟着它走。</li>
 * </ul>
 * 射线都在主线程，每刻有上限；OpenAL 的调用都排到原版的音频线程。界面声、音乐不管。三样在客户端设置里各有开关，全关就是原版。声卡驱动没有 EFX 时只剩多普勒。
 */
public final class Acoustics {
    private static final TagKey<Block> SOFT = tag("sound_soft"), HARD = tag("sound_hard");
    private static final int RAYS = 64, RAYS_PER_TICK = 4, VOICES_PER_TICK = 12;
    /** 每刻最多给几个声音找绕行的路。 */
    private static final int WAYS_PER_TICK = 2;
    static final double SIGHT = 40, SPEED_OF_SOUND = 343.3;

    /** 一个正在放的声音。 */
    private static final class Voice {
        final SoundInstance sound;
        /** 放在哪个刚体上、身上哪一点；没有是 -1。 */
        int body = -1;
        Vec3 local;
        Vec3 last, speed = Vec3.ZERO;
        float loss, gain = 1, high = 1;
        long due;
        /** 从门窗绕过来的：听起来在哪、闷几分。 */
        @Nullable Vec3 seem, shown;
        float around;
        long ways;
        /** 不分方位的，只管总线。 */
        boolean flat;

        Voice(SoundInstance sound) {
            this.sound = sound;
        }
    }

    private static final Map<SoundInstance, Voice> VOICES = new IdentityHashMap<>();
    private static final float[] REACH = new float[RAYS], SOAK = new float[RAYS];
    private static int ray, tick;
    private static float room = 0, decay = 0.3F, delay = 0.01F, bright = 0.8F;
    private static Vec3 ear = Vec3.ZERO, earSpeed = Vec3.ZERO, seat;
    private static boolean wet;
    private static @Nullable ClientLevel level;
    private static int aboard = -1;

    private Acoustics() {}

    private static TagKey<Block> tag(String name) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, name));
    }

    // ---- 主线程 ----

    /** 马上要放的这个声音是在哪个刚体上发出来的（原版直接给了船上坐标）。 */
    public static void from(int body) {
        aboard = body;
    }

    /** 原版刚给它分好声道，还没出声。 */
    public static void started(SoundInstance s, ChannelAccess.@Nullable ChannelHandle to) {
        int on = aboard;
        aboard = -1;
        var mc = Minecraft.getInstance();
        if (to == null || mc.level == null) return;
        Voice v = new Voice(s);
        v.flat = !placed(s);
        v.last = new Vec3(s.getX(), s.getY(), s.getZ());
        if (!v.flat && !(s instanceof TickableSoundInstance)) {
            if (on < 0) on = beside(v.last);
            Colliders.Pose pose = on < 0 ? null : ClientBodies.shown(on, 1);
            if (pose != null) {
                v.body = on;
                v.local = pose.local(v.last);
                v.speed = earSpeed;
            }
        }
        VOICES.put(s, v);
        if (!v.flat && GdynClientConfig.soundMuffle() && !ControlCamera.isActive()) {
            level = mc.level;
            ear = mc.gameRenderer.getMainCamera().getPosition();
            v.loss = loss(v);
            settle(v, 1);
        }
        send(v, to, false);
    }

    static Vec3 ear() {
        return ControlCamera.isActive() ? ControlCamera.listenerPosition() : Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
    }

    private static boolean placed(SoundInstance s) {
        return !s.isRelative() && s.getAttenuation() != SoundInstance.Attenuation.NONE && s.getSource() != SoundSource.MUSIC;
    }

    /** 自己在一个刚体上，声音也挨着它：算是它身上的。 */
    private static int beside(Vec3 at) {
        var p = Minecraft.getInstance().player;
        int id = p == null ? -1 : ClientRiders.on(p);
        return id >= 0 && ClientBodies.near(id, at, 1.5) ? id : -1;
    }

    /** 每个客户端刻末尾，原版已经更新完位置。 */
    public static void tick(Map<SoundInstance, ChannelAccess.ChannelHandle> playing, java.util.function.Consumer<Runnable> audio) {
        var mc = Minecraft.getInstance();
        if (mc.level != level) {
            level = mc.level;
            VOICES.clear();
            seat = null;
            room = 0;
        }
        VOICES.keySet().removeIf(s -> !playing.containsKey(s));
        if (level == null || mc.player == null) return;
        tick++;
        boolean rts = ControlCamera.isActive(), echo = !rts && GdynClientConfig.soundEcho(), muffle = !rts && GdynClientConfig.soundMuffle(),
                doppler = !rts && GdynClientConfig.soundDoppler();
        ear = mc.gameRenderer.getMainCamera().getPosition();
        // 按水面实际高度算，头刚出水就算出来了
        boolean under = mc.gameRenderer.getMainCamera().getFluidInCamera() == net.minecraft.world.level.material.FogType.WATER, crossed = under != wet;
        wet = under;
        var eyes = mc.getCameraEntity() == null ? mc.player : mc.getCameraEntity();
        Vec3 now = eyes.getRootVehicle().position();
        Vec3 went = seat == null || !doppler ? Vec3.ZERO : now.subtract(seat);
        seat = now;
        earSpeed = went.lengthSqr() > 100 ? Vec3.ZERO : earSpeed.lerp(went.scale(20), 0.4);
        if (echo) look();
        measure(!echo);

        int budget = VOICES_PER_TICK, ways = WAYS_PER_TICK;
        for (Voice v : VOICES.values()) {
            var to = playing.get(v.sound);
            if (v.flat) {
                send(v, to, false);
                continue;
            }
            Vec3 at = new Vec3(v.sound.getX(), v.sound.getY(), v.sound.getZ());
            boolean moved = false;
            if (v.body >= 0) {
                var pose = ClientBodies.shown(v.body, 1);
                if (pose == null) v.body = -1;
                else {
                    at = pose.world(v.local);
                    moved = true;
                }
            }
            if (v.body < 0 && !(v.sound instanceof TickableSoundInstance)) at = v.last;
            Vec3 d = at.subtract(v.last);
            v.last = at;
            v.speed = !doppler || d.lengthSqr() > 100 ? Vec3.ZERO : v.speed.lerp(d.scale(20), 0.4);
            if (!muffle) v.loss = 0;
            else if (crossed || tick >= v.due && budget-- > 0) {   // 进出水那一下全部重算，不排队
                v.loss = loss(v);
                v.due = tick + 4;
            }
            if (!muffle || v.loss < 0.9F) v.seem = null;
            else if (tick >= v.ways && ways-- > 0) {
                around(v);
                v.ways = tick + 8;
            }
            if (v.seem != null || v.shown != null) {
                // 慢慢挪过去，开关门的时候不会一下子跳方向
                Vec3 want = v.seem != null ? v.seem : at;
                v.shown = v.shown == null ? at.lerp(want, 0.3) : v.shown.lerp(want, 0.3);
                if (v.seem == null && v.shown.distanceToSqr(at) < 0.04) v.shown = null;
                moved = true;
            }
            settle(v, crossed ? 1 : 0.35F);
            send(v, to, moved);
        }
        float[] r = {room, decay, delay, bright};
        Vec3 me = earSpeed;
        if (!VOICES.isEmpty()) audio.accept(() -> Efx.room(r, me));
    }

    private static void settle(Voice v, float rate) {
        float loss = v.seem != null ? Math.min(v.around, v.loss) : v.loss, air = GdynClientConfig.soundMuffle() ? (float) (v.last.distanceTo(ear) * 0.004) : 0;   // 空气先吃掉高的
        v.gain = Mth.lerp(rate, v.gain, Math.max(0.12F, (float) Math.exp(-0.32 * loss)));
        v.high = Mth.lerp(rate, v.high, Math.max(0.015F, (float) Math.exp(-loss - air)));
    }

    private static void send(Voice v, ChannelAccess.ChannelHandle to, boolean moved) {
        var bus = Mixer.bus(v.sound);
        float gain = v.gain * bus.gain * Mixer.yield(v.sound, bus), high = v.high * bus.high * (v.sound instanceof Playing p ? Mixer.high(p) : 1);
        Vec3 at = v.shown != null ? v.shown : v.last, speed = v.speed;
        boolean dry = v.flat || room <= 0.001F;
        to.execute(c -> {
            if (moved) c.setSelfPosition(at);
            Efx.voice(c, gain, high, speed, dry);
        });
    }

    /** 直着听闷得厉害的：看看能不能从门窗绕过来。绕得过来就从那个口子传来，按走的路算远近，每拐一次闷一点。 */
    private static void around(Voice v) {
        double far = v.last.distanceTo(ear);
        v.seem = null;
        if (far > 40) return;
        Ways.Way w = Ways.find(level, ear, v.last, 14 + far * 2.2);
        if (w == null) return;
        float loss = 0.2F + 0.3F * w.turns() + (float) Math.max(0, w.length() - far) * 0.05F;
        if (loss >= v.loss) return;
        v.seem = ear.add(w.corner().subtract(ear).normalize().scale(w.length()));
        v.around = loss;
    }

    /** 声源到耳朵隔着多少东西。直着、从上面、从两边各看一次，取最通的；绕过来的多少闷一点。 */
    private static float loss(Voice v) {
        Vec3 to = v.last, way = to.subtract(ear);
        double far = way.length();
        boolean source = level.getFluidState(BlockPos.containing(to)).is(FluidTags.WATER);
        // 自己身边的水花、划水是在水面上响的，脚下那格是水不等于隔着水
        float water = source == wet || far < 2.5 && !wet ? wet ? 1.2F : 0 : wet ? 2.2F : 1.6F;
        if (far < 1 || far > 96) return water;
        float best = through(ear, to, ear, to, v.body);
        if (best > 0.4F) {
            Vec3 side = new Vec3(-way.z, 0, way.x);
            side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
            double r = Math.min(2, far * 0.3);
            Vec3 mid = ear.add(way.scale(0.5));
            for (Vec3 off : new Vec3[]{new Vec3(0, r, 0), side.scale(r), side.scale(-r)}) {
                Vec3 via = mid.add(off);
                best = Math.min(best, 0.5F + through(ear, via, ear, to, v.body) + through(via, to, ear, to, v.body));
                if (best <= 0.5F) break;
            }
        }
        return Math.min(8, best) + water;
    }

    /** {@code from} 到 {@code to} 这一段穿过的方块和物体，一格石头算 1。 */
    private static float through(Vec3 from, Vec3 to, Vec3 ear, Vec3 source, int own) {
        float[] sum = {0};
        BlockPos start = BlockPos.containing(ear), end = BlockPos.containing(source);
        var seen = CollisionContext.empty();
        BlockGetter.traverseBlocks(from, to, sum, (s, p) -> {
            if (p.equals(end) || p.equals(start)) return null;   // 声音就是这一格发出来的，耳朵也不会在实心里
            BlockState b = level.getBlockState(p);
            if (b.isAir()) return null;
            var shape = b.getCollisionShape(level, p, seen);
            if (shape.isEmpty()) return null;
            if (!Block.isShapeFullBlock(shape) && shape.clip(from, to, p) == null) return null;
            s[0] += block(b) * (Block.isShapeFullBlock(shape) ? 1 : 0.4F);
            return s[0] > 8 ? s : null;
        }, s -> s);
        double length = to.distanceTo(from);
        Vec3 way = to.subtract(from).scale(1 / Math.max(1e-6, length));
        var hit = length < 1.5 ? null : ClientBodies.ray(from, way, length - 0.6);
        if (hit != null && hit.syncId() != own && hit.distance() > 0.2) sum[0] += 0.8F;
        return sum[0];
    }

    private static float block(BlockState b) {
        if (b.is(BlockTags.LEAVES)) return 0.15F;
        return b.is(SOFT) ? 1.3F : b.is(HARD) ? 1 : 0.7F;
    }

    /** 这一刻往几个方向看看多远有墙。方向是均匀撒在球上的 64 个，一轮十几刻。 */
    private static void look() {
        for (int i = 0; i < RAYS_PER_TICK; i++) {
            int n = ray = (ray + 1) % RAYS;
            int k = n * 27 % RAYS;   // 打散，相邻两条不挨着
            double y = 1 - (k + 0.5) * 2 / RAYS, r = Math.sqrt(1 - y * y), a = k * 2.399963;
            Vec3 to = ear.add(Math.cos(a) * r * SIGHT, y * SIGHT, Math.sin(a) * r * SIGHT);
            var hit = level.clip(new ClipContext(ear, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
            if (hit.getType() == HitResult.Type.MISS) {
                REACH[n] = (float) SIGHT;
                SOAK[n] = 1;
            } else {
                BlockState b = level.getBlockState(hit.getBlockPos());
                if (b.is(BlockTags.LEAVES)) {
                    // 树叶是多孔植被，不算密闭天花板，也不产生山洞反射回音
                    REACH[n] = (float) SIGHT;
                    SOAK[n] = 1;
                } else {
                    REACH[n] = (float) hit.getLocation().distanceTo(ear);
                    SOAK[n] = b.is(SOFT) ? 0.55F : b.is(HARD) ? 0.05F : 0.16F;
                }
            }
        }
    }

    /** 混响时间按赛宾公式：空腔越大越长，漏出去的、被吸掉的越多越短。 */
    private static void measure(boolean flat) {
        float reach = 0, soak = 0, open = 0;
        for (int i = 0; i < RAYS; i++) {
            reach += Math.min(REACH[i], 32);
            soak += SOAK[i];
            if (SOAK[i] >= 1) open++;
        }
        reach /= RAYS;
        soak /= RAYS;
        open /= RAYS;
        float closed = 1 - open;
        // 平地上一半的射线都打在地面，不算屋子
        float want = flat ? 0 : Mth.clamp((closed - 0.55F) / 0.45F, 0, 1);
        want *= want * Mth.clamp(1.15F - soak, 0.2F, 1);
        float ease = 0.12F;
        room = Mth.lerp(ease, room, want < 0.002F ? 0 : want * 0.75F);
        if (room < 0.001F) room = 0;
        decay = Mth.lerp(ease, decay, Mth.clamp(0.045F * reach / Math.max(0.03F, soak), 0.15F, 7));
        delay = Mth.lerp(ease, delay, Mth.clamp(reach / (float) SPEED_OF_SOUND, 0.002F, 0.09F));
        bright = Mth.lerp(ease, bright, wet ? 0.15F : Mth.clamp(1.05F - soak * 1.4F, 0.25F, 0.95F));
    }

    // ---- 测试和调试看的 ----

    /** 混响多响（0 是没有）、多长（秒）。 */
    public static float[] room() {
        return new float[]{room, decay};
    }

    /** 名字里带 {@code id} 的声音现在的 {整体、高频、朝耳朵靠近的速度}；没在放是 null。 */
    public static float @Nullable [] heard(String id) {
        for (Voice v : VOICES.values()) {
            if (!v.sound.getLocation().toString().contains(id)) continue;
            Vec3 way = ear.subtract(v.last).normalize();
            return new float[]{v.gain, v.high, (float) (v.speed.dot(way) - earSpeed.dot(way))};
        }
        return null;
    }

    /** 名字里带 {@code id} 的声音听起来在哪，没在放是 null。 */
    public static @Nullable Vec3 seems(String id) {
        for (Voice v : VOICES.values()) if (v.sound.getLocation().toString().contains(id)) return v.shown != null ? v.shown : v.last;
        return null;
    }

    /**
     * 一个占着声道的声音，调试画面用。
     *
     * @param heard 听起来在哪，绕过来的和 {@code at} 不一样
     * @param loss 闷了几格石头那么多
     */
    public record Shown(String id, Vec3 at, Vec3 heard, float gain, float high, float loss, boolean around, boolean flat, String bus) {}

    public static java.util.List<Shown> voices() {
        return VOICES.values().stream().map(v -> new Shown(v.sound.getLocation().toString(), v.last, v.shown != null ? v.shown : v.last, v.gain, v.high, v.loss, v.seem != null, v.flat, Mixer.bus(v.sound).name)).toList();
    }

    /** 声卡驱动支持不支持混响和滤波；还没放过声音是 false。 */
    public static boolean efx() {
        return Efx.on;
    }

    /** 音频线程报过什么错，没有是 0。 */
    public static int error() {
        return Efx.error;
    }

    // ---- 音频线程 ----

    private static final class Efx {
        private static long context;
        private static volatile boolean on;
        private static volatile int error;
        private static int slot, reverb, filter;

        /** 声音设备换过、重载过就全部重建；旧的跟着旧设备一起没了。 */
        private static void ready() {
            long now = ALC10.alcGetCurrentContext();
            if (now == context) return;
            context = now;
            on = false;
            if (now == 0) return;
            AL10.alDopplerFactor(1);
            AL11.alSpeedOfSound((float) SPEED_OF_SOUND);
            if (!ALC10.alcIsExtensionPresent(ALC10.alcGetContextsDevice(now), "ALC_EXT_EFX")) return;
            AL10.alGetError();
            slot = EXTEfx.alGenAuxiliaryEffectSlots();
            reverb = EXTEfx.alGenEffects();
            filter = EXTEfx.alGenFilters();
            EXTEfx.alEffecti(reverb, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_REVERB);
            EXTEfx.alFilteri(filter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
            on = AL10.alGetError() == AL10.AL_NO_ERROR;
        }

        static void room(float[] r, Vec3 speed) {
            ready();
            AL10.alListener3f(AL10.AL_VELOCITY, (float) speed.x, (float) speed.y, (float) speed.z);
            if (!on) return;
            EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_GAIN, Math.min(1, r[0]));
            EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_GAINHF, r[3]);
            EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_DECAY_TIME, r[1]);
            EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_DECAY_HFRATIO, Mth.clamp(r[3], 0.1F, 1));
            EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_REFLECTIONS_DELAY, r[2]);
            EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_LATE_REVERB_DELAY, r[2]);
            EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_DENSITY, Mth.clamp(r[2] * 40, 0.2F, 1));
            EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, reverb);
            check();
        }

        static void voice(Channel c, float gain, float high, Vec3 speed, boolean dry) {
            ready();
            AL10.alSource3f(c.source, AL10.AL_VELOCITY, (float) speed.x, (float) speed.y, (float) speed.z);
            if (!on) return;
            // 滤波器的数值设到声源上那一刻就抄过去了，一个轮着用
            if (gain > 0.995F && high > 0.995F) AL10.alSourcei(c.source, EXTEfx.AL_DIRECT_FILTER, EXTEfx.AL_FILTER_NULL);
            else {
                EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAIN, gain);
                EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, high);
                AL10.alSourcei(c.source, EXTEfx.AL_DIRECT_FILTER, filter);
            }
            if (dry) AL11.alSource3i(c.source, EXTEfx.AL_AUXILIARY_SEND_FILTER, EXTEfx.AL_EFFECTSLOT_NULL, 0, EXTEfx.AL_FILTER_NULL);
            else {
                EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAIN, (float) Math.sqrt(gain));
                EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, (float) Math.sqrt(high));
                AL11.alSource3i(c.source, EXTEfx.AL_AUXILIARY_SEND_FILTER, slot, 0, filter);
            }
            check();
        }

        private static void check() {
            int e = AL10.alGetError();
            if (e == AL10.AL_NO_ERROR || error != 0) return;
            error = e;
            com.mojang.logging.LogUtils.getLogger().warn("Room sound got OpenAL error {}", Integer.toHexString(e));
        }
    }
}
