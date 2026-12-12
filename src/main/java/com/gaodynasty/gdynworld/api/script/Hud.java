package com.gaodynasty.gdynworld.api.script;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * 表现事件的现成写法：服务端脚本一行调用，发 {@link ScriptEvents} 给客户端，由内置客户端脚本 {@code core:BasicHud} 画出来
 * （关掉或换掉它就换表现，频道和字段见各方法）。内核不画任何东西。
 * <pre>{@code
 * Hud.cast(boss, Component.translatable("skill.mymod.nuke"), 60);     // 头顶读条 3 秒
 * Hud.mark(target, 40);                                                // 点名：目标头顶闪红色准星
 * Hud.popup(target, Component.literal("冰火湮灭!"), 0x7FDBFF, 1.4F);   // 飘一个机制词条
 * Hud.banner(level, boss.position(), 64, Component.translatable("phase.mymod.blood_moon"), Component.empty(), 3);
 * Hud.env(level, boss.position(), 40, "mymod:blood_moon", Hud.Env.of().fog(0x5A0A12).sky(0x3A0508).fogRange(4, 48), 0);
 * Hud.music(level, boss.position(), 64, "server:sounds/boss_theme", 0.8F, 40);
 * }</pre>
 */
public final class Hud {
    public static final String POPUP = "lordera:popup";
    public static final String MARK = "lordera:mark";
    public static final String CAST = "lordera:cast";
    public static final String EMOTE = "lordera:emote";
    public static final String BANNER = "lordera:banner";
    public static final String FOV = "lordera:fov";
    public static final String HITSTOP = "lordera:hitstop";
    public static final String SHAKE = "lordera:camera_shake";
    public static final String ENV = "lordera:env";
    public static final String MUSIC = "lordera:music";

    private Hud() {}

    /** 头顶飘字（伤害、暴击、机制词条）：{@code entity text color scale}。 */
    public static void popup(Entity entity, Component text, int rgb, float scale) {
        ScriptEvents.of(POPUP).entity("entity", entity).text("text", text).integer("color", rgb).num("scale", scale).tracking(entity);
    }

    /** 点名锁定标：{@code entity ticks color}。 */
    public static void mark(Entity entity, int ticks) {
        mark(entity, ticks, 0xFF3B30);
    }

    public static void mark(Entity entity, int ticks, int rgb) {
        ScriptEvents.of(MARK).entity("entity", entity).integer("ticks", ticks).integer("color", rgb).tracking(entity);
    }

    /** 头顶读条 / 蓄力条：{@code entity text ticks}；{@link #castEnd} 提前撤。 */
    public static void cast(Entity entity, Component label, int ticks) {
        ScriptEvents.of(CAST).entity("entity", entity).text("text", label).integer("ticks", ticks).tracking(entity);
    }

    public static void castEnd(Entity entity) {
        ScriptEvents.of(CAST).entity("entity", entity).integer("ticks", 0).tracking(entity);
    }

    /** 头顶表情：{@code entity icon ticks}。{@code icon} 是精灵图 ID（{@code hud/heart/full}）、物品 ID 或内置短名（{@code alert} {@code question} {@code sweat} {@code sleep} {@code heart}）。 */
    public static void emote(Entity entity, String icon, int ticks) {
        ScriptEvents.of(EMOTE).entity("entity", entity).str("icon", icon).integer("ticks", ticks).tracking(entity);
    }

    /** 屏幕中上方的横幅字幕（转阶段、大招名）：{@code title subtitle seconds color}。 */
    public static void banner(ServerLevel level, Vec3 pos, double radius, Component title, Component subtitle, double seconds) {
        banner(level, pos, radius, title, subtitle, seconds, 0xFFFFFF);
    }

    public static void banner(ServerLevel level, Vec3 pos, double radius, Component title, Component subtitle, double seconds, int rgb) {
        ScriptEvents.of(BANNER).text("title", title).text("subtitle", subtitle).num("seconds", seconds).integer("color", rgb)
                .near(level, pos, radius);
    }

    /** 视野脉冲：{@code amount}（正数拉远、负数拉近，0.15 = 视野大 15%），{@code seconds} 内回到原样。离 {@code pos} 越远越弱。 */
    public static void fov(ServerLevel level, Vec3 pos, double radius, double amount, double seconds) {
        ScriptEvents.of(FOV).vec("pos", pos).num("radius", radius).num("amount", amount).num("seconds", seconds).near(level, pos, radius);
    }

    /** 顿帧：附近玩家的画面停 {@code millis} 毫秒（只停客户端的实体动画和插值，服务端照常）。 */
    public static void hitstop(ServerLevel level, Vec3 pos, double radius, int millis) {
        ScriptEvents.of(HITSTOP).integer("millis", millis).near(level, pos, radius);
    }

    /** 镜头晃动（转角，度），离得越远越弱。和着色器的 {@code Vfx.shake}（画面扭曲）可以一起用。 */
    public static void shake(ServerLevel level, Vec3 pos, double radius, double degrees, double seconds) {
        ScriptEvents.of(SHAKE).vec("pos", pos).num("radius", radius).num("degrees", degrees).num("seconds", seconds).near(level, pos, radius);
    }

    /** 一片区域的氛围（雾色、天空色、雾的远近），只改客户端显示。 */
    public static final class Env {
        int fog = -1, sky = -1;
        float near = -1, far = -1;

        public static Env of() {
            return new Env();
        }

        public Env fog(int rgb) {
            this.fog = rgb & 0xFFFFFF;
            return this;
        }

        public Env sky(int rgb) {
            this.sky = rgb & 0xFFFFFF;
            return this;
        }

        /** 雾从 {@code near} 格开始、{@code far} 格完全看不见。 */
        public Env fogRange(double near, double far) {
            this.near = (float) near;
            this.far = (float) far;
            return this;
        }
    }

    /**
     * 以 {@code center} 为中心、{@code radius} 格内的氛围（边上 20% 渐变），{@code id} 区分同时存在的几片，同 ID 再发就替换。
     * {@code seconds} 为 0 时一直生效，直到 {@link #envClear}。发给 {@code radius + 32} 格内的玩家。
     */
    public static void env(ServerLevel level, Vec3 center, double radius, String id, Env env, double seconds) {
        ScriptEvents.of(ENV).str("id", id).vec("center", center).num("radius", radius).integer("fog", env.fog).integer("sky", env.sky)
                .num("near", env.near).num("far", env.far).num("seconds", seconds).near(level, center, radius + 32);
    }

    public static void envClear(ServerLevel level, String id) {
        ScriptEvents.of(ENV).str("id", id).bool("clear", true).dimension(level);
    }

    /** 背景音乐（内置声音事件或外置 {@code server:sounds/x}），{@code fadeTicks} 刻淡入、旧的淡出；原版音乐暂停。 */
    public static void music(ServerPlayer player, String id, float volume, int fadeTicks) {
        ScriptEvents.of(MUSIC).str("id", id).num("volume", volume).integer("fade", fadeTicks).to(player);
    }

    public static void music(ServerLevel level, Vec3 pos, double radius, String id, float volume, int fadeTicks) {
        ScriptEvents.of(MUSIC).str("id", id).num("volume", volume).integer("fade", fadeTicks).near(level, pos, radius);
    }

    /** 停背景音乐（淡出），原版音乐恢复。 */
    public static void musicStop(ServerPlayer player, int fadeTicks) {
        ScriptEvents.of(MUSIC).str("id", "").integer("fade", fadeTicks).to(player);
    }

    public static void musicStop(ServerLevel level, Vec3 pos, double radius, int fadeTicks) {
        ScriptEvents.of(MUSIC).str("id", "").integer("fade", fadeTicks).near(level, pos, radius);
    }
}
