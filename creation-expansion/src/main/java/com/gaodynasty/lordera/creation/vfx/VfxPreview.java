package com.gaodynasty.lordera.creation.vfx;

import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Vfx;
import com.gaodynasty.gdynworld.internal.client.fx.ShaderFx;
import com.gaodynasty.gdynworld.internal.client.fx.emitter.EmitterFx;
import com.gaodynasty.gdynworld.internal.client.sound.ClientSounds;
import com.gaodynasty.gdynworld.internal.fx.EmitterNet;
import com.gaodynasty.gdynworld.internal.fx.EmitterSpec;
import com.gaodynasty.gdynworld.internal.fx.VfxDefs;
import com.gaodynasty.gdynworld.internal.fx.VfxOut;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 编辑器的预览：在自己电脑的世界里真的放，别人看不见。时间自己走，能停、能放慢、能跳到任何一刻。
 * 镜头换成一个只在本机有的实体，绕着特效转，关掉时换回来。
 */
final class VfxPreview implements VfxOut {
    private static final int[] TIMES = {-1, 6000, 13000, 18000};

    private record Later(double at, Runnable what) {}

    /** 着色器层：时间不按游戏走，所以每刻按进度重新放一次。 */
    private record Shader(ResourceLocation id, Shaders.Look look, Vec3 pos, int entity, Vec3 end, int endEntity, double from) {}

    private final Minecraft mc = Minecraft.getInstance();
    private final Vec3 anchor = ground();
    private final Map<Long, Shader> shaders = new HashMap<>();
    private final List<Later> waiting = new ArrayList<>();
    private Vfx.Handle handle = new Vfx.Handle();
    private @Nullable VfxDefs.Def def;
    private long next = -1L << 40;
    /** 正在放的这一层从第几秒开始。 */
    private double from;
    private boolean quiet;

    private double at;
    private long mark = System.nanoTime();
    double speed = 1, total = 3;
    boolean playing = true, repeat = true, onSelf;
    double radius = 2, seconds = 2;
    int color = 0x6C9EF8, daylight;

    private final @Nullable Entity camera;
    private final @Nullable Entity before;
    private final CameraType view;
    float yaw, pitch = 18, distance = 7;
    /** 特效该落在屏幕哪儿，离正中多远（占半屏的比例）。 */
    float offX, offY;

    VfxPreview() {
        yaw = mc.player.getYRot();
        before = mc.getCameraEntity();
        view = mc.options.getCameraType();
        camera = EntityType.MARKER.create(mc.level);
        aim();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.setCameraEntity(camera);
    }

    /** 面前 4 格的地面。 */
    private Vec3 ground() {
        Vec3 look = mc.player.getLookAngle().multiply(1, 0, 1), p = mc.player.position().add((look.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : look.normalize()).scale(4));
        var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(p.add(0, 2, 0), p.add(0, -6, 0), net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? p : hit.getLocation();
    }

    void close() {
        clear();
        mc.options.setCameraType(view);
        mc.setCameraEntity(before == null || before.isRemoved() ? mc.player : before);
    }

    /** 镜头绕着特效摆好，让它落在界面中间那块空地上。 */
    void aim() {
        if (camera == null) return;
        Vec3 to = (onSelf ? mc.player.position() : anchor).add(0, 1, 0);
        Vec3 look = Vec3.directionFromRotation(pitch, yaw), right = Vec3.directionFromRotation(0, yaw + 90), up = right.cross(look);
        double half = Math.tan(Math.toRadians(mc.options.fov().get() / 2.0)) * distance, wide = half * mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight());
        Vec3 eye = to.subtract(look.scale(distance)).subtract(right.scale(offX * wide)).add(up.scale(offY * half));
        camera.moveTo(eye.x, eye.y, eye.z, yaw, pitch);
        camera.setOldPosAndRot();
    }

    double time() {
        long now = System.nanoTime();
        if (playing) at += Math.min(0.25, (now - mark) / 1e9) * speed;
        mark = now;
        return at;
    }

    void show(@Nullable VfxDefs.Def def) {
        this.def = def;
        seek(time());
    }

    /** 从头算到这一刻。声音、震屏和原版粒子只在真的放到那里时才出。 */
    void seek(double to) {
        clear();
        at = Math.max(0, to);
        mark = System.nanoTime();
        if (def == null) return;
        handle = new Vfx.Handle();
        quiet = at > 0.05;
        from = 0;
        def.play(args(), handle, this);
        run();
        quiet = false;
    }

    private Vfx.Args args() {
        Vfx.Args a = Vfx.previewArgs().at(anchor).radius(radius).seconds(seconds).color(color);
        if (onSelf) return a.self(mc.player).to(mc.player.position().add(mc.player.getLookAngle().multiply(1, 0, 1).normalize().scale(4)));
        return a.from(anchor.add(0, 8, 0)).to(anchor);
    }

    private void clear() {
        handle.stop();
        waiting.clear();
        shaders.keySet().forEach(ShaderFx::stop);
        shaders.clear();
    }

    private void run() {
        for (var it = new ArrayList<>(waiting).iterator(); it.hasNext(); ) {
            Later l = it.next();
            if (l.at > at) continue;
            waiting.remove(l);
            from = l.at;
            l.what.run();
        }
    }

    void tick() {
        if (mc.level == null) return;
        if (daylight > 0) mc.level.setDayTime(TIMES[daylight]);   // 只改自己看到的，服务端下次对时就回来
        double t = time();
        if (playing && t >= total) {
            if (repeat) seek(0);
            else playing = false;
            return;
        }
        run();
        shaders.forEach((h, s) -> {
            int ticks = Shaders.ticksOf(s.look), in = (int) Math.round((t - s.from) * 20);
            if (ticks > 0 && in > ticks) ShaderFx.stop(h);
            else ShaderFx.playFrom(h, s.id, s.look, s.pos, s.entity, s.end, s.endEntity, mc.level.getGameTime() - in);
        });
    }

    // ---- 一层一层放出来 ----

    @Override
    public void later(Vfx.Handle handle, double seconds, Runnable what) { waiting.add(new Later(seconds, what)); }

    private static int id(@Nullable Entity e) { return e == null ? -1 : e.getId(); }

    @Override
    public void shader(Vfx.Handle handle, String id, Shaders.Look look, Vec3 pos, @Nullable Entity entity, Vec3 end, @Nullable Entity endEntity) {
        shaders.put(next--, new Shader(ResourceLocation.parse(id), look, pos, id(entity), end, id(endEntity), from));
    }

    @Override
    public void emitter(Vfx.Handle handle, EmitterSpec spec, double seconds, Vec3 pos, Vector3f direction, @Nullable Entity entity, float y, Vec3 end, @Nullable Entity endEntity) {
        long h = next--;
        double start = from;
        EmitterFx.play(new EmitterNet.Play(h, spec, 0x5EED, 0, (float) seconds, pos, direction, id(entity), y, end, id(endEntity)), () -> time() - start);
        handle.onStop(() -> EmitterFx.remove(h));
    }

    @Override
    public void particle(ParticleOptions particle, Vec3 pos, int count, Vec3 spread, double speed) {
        if (quiet) return;
        var r = mc.level.random;
        if (count == 0) mc.level.addParticle(particle, pos.x, pos.y, pos.z, spread.x * speed, spread.y * speed, spread.z * speed);
        for (int i = 0; i < Math.min(count, 2000); i++) mc.level.addParticle(particle, pos.x + r.nextGaussian() * spread.x, pos.y + r.nextGaussian() * spread.y, pos.z + r.nextGaussian() * spread.z,
                r.nextGaussian() * speed, r.nextGaussian() * speed, r.nextGaussian() * speed);
    }

    @Override
    public void sound(Vfx.Handle handle, String id, SoundSource source, float volume, float pitch, Vec3 pos, @Nullable Entity entity, boolean loop, double seconds) {
        if (!quiet) ClientSounds.play(id, pos, -1, -1, false, Mth.clamp(volume, 0, 4), pitch, java.util.Map.of());
    }

    @Override
    public void shake(Vec3 pos, double radius, double seconds, double strength) {
        if (!quiet) shader(handle, "gdynworld:screen_warp", Shaders.screen().seconds(seconds).param(0, strength), pos, null, pos, null);
    }
}
