package com.gaodynasty.gdynworld.api.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 客户端脚本用：这一刻的天空和环境条件，给自己画天空、大气、天气、水下效果时判断用。只读，随时可取（渲染线程，世界加载着）。
 * <p>着色器里同样的数据：{@code uniform vec3 SunDir;}、{@code uniform vec3 MoonDir;}（相机相对的单位向量，地平线以下 y 为负），
 * {@code uniform vec4 CameraMedium;} = (介质：0 空气、1 水、2 熔岩、3 细雪；维度天空：0 主世界式、1 下界式、2 末地式、3 其他；
 * 有没有天空光 0 / 1；天空变暗 0～1)。地形通道和世界后处理通道都会填。
 *
 * @param sun       太阳方向（单位向量）
 * @param moon      月亮方向，总是太阳的反方向
 * @param dayTime   原版 {@code getTimeOfDay}，0～1，0 是正午
 * @param rain      雨强 0～1（天气过渡时连续变化）
 * @param thunder   雷暴强度 0～1
 * @param medium    相机所在的介质（原版雾的分类）
 * @param dimension 维度 ID
 * @param effects   维度用哪一类原版天空（看维度类型的 effects）
 * @param skyLight  维度有没有天空光
 * @param skyDarken 原版天空变暗量（夜晚、雨天越大），0～1
 * @param stars     原版星星亮度 0～1
 */
public record SkyState(Vec3 sun, Vec3 moon, float dayTime, float rain, float thunder, FogType medium,
                       ResourceLocation dimension, Effects effects, boolean skyLight, float skyDarken, float stars) {
    public enum Effects { OVERWORLD, NETHER, END, OTHER }

    /** 当前世界没加载时返回 null。 */
    @Nullable
    public static SkyState current() {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null) return null;
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
        float day = level.dimensionType().fixedTime().isPresent() ? level.getTimeOfDay(partial) : glide(level, partial);
        double t = day * Math.PI * 2;
        var sun = new Vec3(-Math.sin(t), Math.cos(t), 0);
        var camera = mc.gameRenderer.getMainCamera();
        FogType medium = camera.isInitialized() ? camera.getFluidInCamera() : FogType.NONE;
        return new SkyState(sun, sun.scale(-1), day, level.getRainLevel(partial), level.getThunderLevel(partial), medium,
                level.dimension().location(), effectsOf(level.effects()), level.dimensionType().hasSkyLight(),
                level.getSkyDarken(partial), level.getStarBrightness(partial));
    }

    private static Object world;
    private static double shown;
    private static long last;

    /** 原版的时间一刻跳一格，服务端每秒还要纠正一次；太阳和影子跟着它会一顿一顿的，这里逐帧走，差一点就慢慢追。 */
    private static float glide(net.minecraft.client.multiplayer.ClientLevel level, float partial) {
        long now = System.nanoTime();
        double dt = Math.min(0.25, (now - last) / 1e9), rate = level.getDayTimePerTick() < 0 ? 1 : level.getDayTimePerTick();
        boolean goes = level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DAYLIGHT) && !Minecraft.getInstance().isPaused() && level.tickRateManager().runsNormally();
        double target = level.getDayTime() + (goes ? partial * rate : 0);
        last = now;
        if (goes) shown += dt * level.tickRateManager().tickrate() * rate;
        double off = target - shown;
        if (world != level || Math.abs(off) > 60) shown = target;
        else shown += off * Math.min(1, dt * 1.5);
        world = level;
        // 和原版 DimensionType.timeOfDay 同一条曲线，只是不取整
        double d = shown / 24000 - 0.25;
        d -= Math.floor(d);
        return (float) ((d * 2 + 0.5 - Math.cos(d * Math.PI) / 2) / 3);
    }

    static Effects effectsOf(DimensionSpecialEffects effects) {
        if (effects instanceof DimensionSpecialEffects.OverworldEffects) return Effects.OVERWORLD;
        if (effects instanceof DimensionSpecialEffects.NetherEffects) return Effects.NETHER;
        if (effects instanceof DimensionSpecialEffects.EndEffects) return Effects.END;
        return Effects.OTHER;
    }

    /** 着色器用的介质编号。 */
    public int mediumCode() {
        return switch (medium) {
            case WATER -> 1;
            case LAVA -> 2;
            case POWDER_SNOW -> 3;
            default -> 0;
        };
    }
}
