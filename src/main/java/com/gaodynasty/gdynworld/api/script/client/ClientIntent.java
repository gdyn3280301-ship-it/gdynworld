package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.IntentShapes;
import com.gaodynasty.gdynworld.api.script.PartSet;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 客户端看到的一个预告（只读）。位置、进度都按这一帧算（跟着实体的按插值），画法、HUD、音效都从这里读。
 * 形状参数 {@link #shape()} 按种类：圆 {@code [半径, 0, 往下, 往上]}，环 {@code [外, 内, …]}，线 {@code [长, 半宽, …]}，扇形 {@code [半径, 张角, …]}。
 */
public final class ClientIntent {
    final long handle;
    ClientIntents.SpecDef spec;
    double x, y, z;
    float dx, dy, dz;
    int anchor, target, caster;
    long start, impact;
    float[] params;

    ClientIntent(long handle) {
        this.handle = handle;
    }

    public long handle() {
        return handle;
    }

    /** 声明的 ID（{@code IntentSpec.of} 写的）。 */
    public String id() {
        return spec.id();
    }

    /** 形状种类和参数。 */
    public String kind() {
        return spec.kind();
    }

    public float[] shape() {
        return spec.shape();
    }

    public PartSet tags() {
        return spec.tags();
    }

    public boolean hasTag(String tag) {
        return spec.tags().has(tag);
    }

    /** 声明的颜色（ARGB）。 */
    public int color() {
        return spec.color();
    }

    /** 声明的客户端外观 ID（{@code IntentSpec.look("…")}；没写是空串）。 */
    public String look() {
        return spec.clientLook();
    }

    public float param(int i) {
        return i >= 0 && i < 4 ? params[i] : 0;
    }

    /** 这一帧的位置。 */
    public Vec3 pos(float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (anchor >= 0 && mc.level != null) {
            Entity e = mc.level.getEntity(anchor);
            if (e != null) {
                return e.getPosition(partial);
            }
        }
        return new Vec3(x, y, z);
    }

    public Vec3 dir() {
        return new Vec3(dx, dy, dz);
    }

    /** 线的终点（不是线就是位置）。 */
    public Vec3 end(float partial) {
        Vec3 p = pos(partial);
        return kind().equals(IntentShapes.LINE) ? p.add(dir().scale(shape()[0])) : p;
    }

    public long start() {
        return start;
    }

    public long impactAt() {
        return impact;
    }

    /** 0 刚预告 → 1 落地（按这一帧插值）。 */
    public float progress(float partial) {
        Minecraft mc = Minecraft.getInstance();
        long span = impact - start;
        if (span <= 0 || mc.level == null) {
            return 1;
        }
        return Math.clamp((float) ((mc.level.getGameTime() + partial - start) / span), 0, 1);
    }

    /** 还有几刻落地。 */
    public float ticksLeft(float partial) {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? 0 : Math.max(0, impact - mc.level.getGameTime() - partial);
    }

    @Nullable
    public Entity caster() {
        Minecraft mc = Minecraft.getInstance();
        return caster >= 0 && mc.level != null ? mc.level.getEntity(caster) : null;
    }

    @Nullable
    public Entity target() {
        Minecraft mc = Minecraft.getInstance();
        return target >= 0 && mc.level != null ? mc.level.getEntity(target) : null;
    }

    /** 打得到这个实体吗：它是目标，或者在内置形状的范围里（自定义形状只认目标）。 */
    public boolean covers(Entity e) {
        if (e.getId() == target) {
            return true;
        }
        float[] p = shape();
        if (p.length < 4 || !kind().startsWith("lordera:")) {
            return false;
        }
        return new IntentShapes.Builtin(kind(), p[0], p[1], p[2], p[3]).hits(pos(1), dir(), e.getBoundingBox());
    }

    /** 打得到本机玩家吗（HUD 警告用）。 */
    public boolean coversMe() {
        var p = Minecraft.getInstance().player;
        return p != null && covers(p);
    }
}
