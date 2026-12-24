package com.gaodynasty.gdynworld.internal.fx;

import com.gaodynasty.gdynworld.api.ui.Curve;
import com.gaodynasty.gdynworld.api.ui.Gradient;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个粒子发射器的全部参数，算式都已经算成数。服务端发一次，客户端按它算粒子。
 * 长度是格，时间是秒，{@code gravity} 是竖直加速度（负的往下），{@code size} 是半边长，{@code spin} 是每秒多少弧度。
 */
public record EmitterSpec(float rate, int burst, float lifeMin, float lifeMax, int max,
                          Shape shape, float angle, float radius, float sizeX, float sizeY, float sizeZ, boolean shell,
                          float speedMin, float speedMax, float gravity, float drag, float turbulence, Collide collide, float bounce,
                          List<Curve.Point> size, float scaleMin, float scaleMax, List<Gradient.Stop> color,
                          float spinMin, float spinMax, Render render, String texture, int columns, int rows, Blend blend,
                          boolean soft, float light, float trailSeconds, float trailWidth, boolean local) {
    public enum Shape { POINT, SPHERE, HEMISPHERE, CONE, RING, BOX, LINE, SURFACE }
    public enum Collide { NONE, DIE, BOUNCE, STOP }
    /** 面向镜头、沿速度拉长、平放、立体小方块。 */
    public enum Render { BILLBOARD, STRETCH, FLAT, MESH }
    public enum Blend { ALPHA, ADD }

    public static final int MAX = 4096, KEYS = 16;

    public void write(FriendlyByteBuf b) {
        for (float f : new float[]{rate, lifeMin, lifeMax, angle, radius, sizeX, sizeY, sizeZ, speedMin, speedMax, gravity, drag, turbulence, bounce,
                scaleMin, scaleMax, spinMin, spinMax, light, trailSeconds, trailWidth}) b.writeFloat(f);
        b.writeVarInt(burst);
        b.writeVarInt(max);
        b.writeVarInt(columns);
        b.writeVarInt(rows);
        b.writeEnum(shape);
        b.writeEnum(collide);
        b.writeEnum(render);
        b.writeEnum(blend);
        b.writeByte((shell ? 1 : 0) | (soft ? 2 : 0) | (local ? 4 : 0));
        b.writeUtf(texture, 256);
        b.writeVarInt(size.size());
        for (var p : size) b.writeFloat(p.t()).writeFloat(p.v());
        b.writeVarInt(color.size());
        for (var s : color) b.writeFloat(s.t()).writeInt(s.argb());
    }

    public static EmitterSpec read(FriendlyByteBuf b) {
        float[] f = new float[21];
        for (int i = 0; i < f.length; i++) f[i] = b.readFloat();
        int burst = b.readVarInt(), max = b.readVarInt(), columns = b.readVarInt(), rows = b.readVarInt();
        var shape = b.readEnum(Shape.class);
        var collide = b.readEnum(Collide.class);
        var render = b.readEnum(Render.class);
        var blend = b.readEnum(Blend.class);
        int flags = b.readByte();
        String texture = b.readUtf(256);
        List<Curve.Point> size = new ArrayList<>();
        for (int i = Math.min(KEYS, b.readVarInt()); i > 0; i--) size.add(new Curve.Point(b.readFloat(), b.readFloat()));
        List<Gradient.Stop> color = new ArrayList<>();
        for (int i = Math.min(KEYS, b.readVarInt()); i > 0; i--) color.add(new Gradient.Stop(b.readFloat(), b.readInt()));
        return new EmitterSpec(f[0], Math.min(burst, MAX), f[1], f[2], Math.clamp(max, 1, MAX), shape, f[3], f[4], f[5], f[6], f[7], (flags & 1) != 0,
                f[8], f[9], f[10], f[11], f[12], collide, f[13], List.copyOf(size), f[14], f[15], List.copyOf(color),
                f[16], f[17], render, texture, columns, rows, blend, (flags & 2) != 0, f[18], f[19], f[20], (flags & 4) != 0);
    }
}
