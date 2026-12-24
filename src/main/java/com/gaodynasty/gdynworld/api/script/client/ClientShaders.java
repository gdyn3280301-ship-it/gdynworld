package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.internal.client.fx.ShaderFx;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 客户端脚本里放着色器效果（只在本机画，不经过服务端）。写法和服务端的 {@link Shaders} 一样：
 * <pre>{@code
 * long h = ClientShaders.on(npc, "gdynworld:glow", Shaders.billboard(1).loop().color(0x34C759).y(2.2));   // 选中的单位头上一团光
 * ClientShaders.stop(h);
 * ClientShaders.screen("gdynworld:vignette", Shaders.screen().seconds(0.5).color(0xFF2020));
 * }</pre>
 */
public final class ClientShaders {
    private static final AtomicLong NEXT = new AtomicLong(1);

    private ClientShaders() {}

    public static long at(Vec3 pos, String shader, Shaders.Look look) {
        long h = NEXT.getAndIncrement();
        ShaderFx.play(h, ResourceLocation.parse(shader), look, pos, -1);
        return h;
    }

    public static long on(Entity entity, String shader, Shaders.Look look) {
        long h = NEXT.getAndIncrement();
        ShaderFx.play(h, ResourceLocation.parse(shader), look, entity.position(), entity.getId());
        return h;
    }

    /** 两点之间的光束（{@code Shaders.beam(width)}）。 */
    public static long beam(Vec3 from, Vec3 to, String shader, Shaders.Look look) {
        long h = NEXT.getAndIncrement();
        ShaderFx.play(h, ResourceLocation.parse(shader), look, from, -1, to, -1);
        return h;
    }

    public static long beam(Entity from, Entity to, String shader, Shaders.Look look) {
        long h = NEXT.getAndIncrement();
        ShaderFx.play(h, ResourceLocation.parse(shader), look, from.position(), from.getId(), to.position(), to.getId());
        return h;
    }

    public static long screen(String shader, Shaders.Look look) {
        long h = NEXT.getAndIncrement();
        ShaderFx.play(h, ResourceLocation.parse(shader), look, Vec3.ZERO, -1);
        return h;
    }

    /** 自定义网格（{@link Mesh}，坐标相对 {@code pos}），一直放到 {@code stop} 或到时长。 */
    public static long mesh(Vec3 pos, Mesh mesh, String shader, Shaders.Look look) {
        long h = NEXT.getAndIncrement();
        ShaderFx.playMesh(h, ResourceLocation.parse(shader), look, mesh, pos, -1);
        return h;
    }

    /** 自定义网格跟着实体（坐标相对实体脚下 + {@code y}）。 */
    public static long mesh(Entity entity, Mesh mesh, String shader, Shaders.Look look) {
        long h = NEXT.getAndIncrement();
        ShaderFx.playMesh(h, ResourceLocation.parse(shader), look, mesh, entity.position(), entity.getId());
        return h;
    }

    /** 改一个正在放的特效的 uniform，下一帧生效，不用停了重放（每帧在变的值用它）。 */
    public static void set(long handle, String uniform, float... values) {
        ShaderFx.set(handle, uniform, values);
    }

    public static void stop(long handle) {
        ShaderFx.stop(handle);
    }
}
