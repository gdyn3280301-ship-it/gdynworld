package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端脚本的镜头演出：视野脉冲、晃动（转角）、顿帧。都按真实时间（毫秒）算，几个叠加。
 * <pre>{@code
 * ClientCamera.fovPulse(0.2, 0.4);   // 视野先大 20%，0.4 秒内回来（负数是拉近）
 * ClientCamera.shake(3, 0.3);        // 晃 3 度，0.3 秒衰减完
 * ClientCamera.hitstop(60);          // 顿帧 60 毫秒
 * ClientCamera.roll(10);             // 持续歪头 10 度（0 回正），自己每帧改也行
 * ClientCamera.fovScale("mypack:scope", 0.25, 0.15);   // 开镜：视野一直是 1/4，0.15 秒平滑过去
 * ClientCamera.fovScale("mypack:scope", 1, 0.15);      // 收镜：回到 1 倍后自动撤掉
 * }</pre>
 * 持续缩放只改世界的视野，第一人称手不跟着缩；几个来源相乘。脚本被热重载换掉时它登记的缩放自动撤掉。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientCamera {
    private record Pulse(double amount, long start, long millis) {}

    private static final List<Pulse> FOV = new ArrayList<>(), SHAKE = new ArrayList<>();

    /** 一个持续缩放：现在的倍数按时间常数追向目标。 */
    private static final class Scale {
        double current = 1, target = 1, seconds;
    }

    private static final java.util.Map<String, Scale> SCALES = new java.util.LinkedHashMap<>();
    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<String> SCALE_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();
    private static long lastFovMillis;

    /** 持续相机局部偏移（第三人称过肩瞄准、电影机位、载具视角等），按时间常数平滑追向目标。 */
    private static final class Offset {
        double curR, curU, curF;
        double tgtR, tgtU, tgtF;
        double seconds;
    }

    private static final java.util.Map<String, Offset> OFFSETS = new java.util.LinkedHashMap<>();
    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<String> OFFSET_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();
    private static long lastOffsetMillis;
    private static float roll;
    private static long hitstopUntil;
    private static boolean frozeByUs;

    private ClientCamera() {}

    public static void fovPulse(double amount, double seconds) {
        add(FOV, amount, seconds);
    }

    /**
     * 持续视野缩放：来源 {@code id} 的倍数在 {@code seconds} 秒左右平滑变到 {@code multiplier}（0.05～4，1 = 不缩；0 秒立刻到）。
     * 回到 1 倍后这个来源自动撤掉。
     */
    public static void fovScale(String id, double multiplier, double seconds) {
        Scale s = SCALES.computeIfAbsent(SCALE_OWNERS.tag(id), k -> new Scale());
        s.target = Math.max(0.05, Math.min(4, multiplier));
        s.seconds = Math.max(0, seconds);
        if (s.seconds == 0) {
            s.current = s.target;
        }
    }

    /** 来源 {@code id} 现在的倍数（没有是 1）。 */
    public static double fovScale(String id) {
        Scale s = SCALES.get(id);
        return s == null ? 1 : s.current;
    }

    public static void shake(double degrees, double seconds) {
        add(SHAKE, degrees, seconds);
    }

    public static void roll(double degrees) {
        roll = (float) degrees;
    }

    /**
     * 持续相机局部偏移（右/上/前，单位：格，作用于第三人称背视角，带防穿墙检测）：
     * 在 {@code seconds} 秒左右平滑过渡到目标偏移；全部回到 0 后该来源自动撤掉。
     */
    public static void offset(String id, double right, double up, double forward, double seconds) {
        Offset o = OFFSETS.computeIfAbsent(OFFSET_OWNERS.tag(id), k -> new Offset());
        o.tgtR = Math.max(-4.0, Math.min(4.0, right));
        o.tgtU = Math.max(-3.0, Math.min(3.0, up));
        o.tgtF = Math.max(-4.0, Math.min(4.0, forward));
        o.seconds = Math.max(0.0, seconds);
        if (o.seconds == 0.0) {
            o.curR = o.tgtR;
            o.curU = o.tgtU;
            o.curF = o.tgtF;
        }
    }

    /** 平滑收回指定来源的相机偏移。 */
    public static void clearOffset(String id, double seconds) {
        if (!OFFSETS.containsKey(id)) return;
        offset(id, 0.0, 0.0, 0.0, seconds);
    }

    /** 引擎用（CameraMixin）：按真实帧时间推进并汇总当前全部相机局部偏移 [right, up, forward]，无偏移时返回 null。 */
    public static double[] sampleOffset() {
        if (OFFSETS.isEmpty()) {
            lastOffsetMillis = Util.getMillis();
            return null;
        }
        long now = Util.getMillis();
        double dt = Math.min(0.1, Math.max(0.0, (now - lastOffsetMillis) / 1000.0));
        lastOffsetMillis = now;
        double sumR = 0.0, sumU = 0.0, sumF = 0.0;
        for (var it = OFFSETS.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            Offset o = e.getValue();
            if (o.seconds <= 0.0) {
                o.curR = o.tgtR;
                o.curU = o.tgtU;
                o.curF = o.tgtF;
            } else {
                double decay = Math.exp(-dt * 4.5 / o.seconds);
                o.curR = o.tgtR + (o.curR - o.tgtR) * decay;
                o.curU = o.tgtU + (o.curU - o.tgtU) * decay;
                o.curF = o.tgtF + (o.curF - o.tgtF) * decay;
            }
            if (Math.abs(o.curR - o.tgtR) < 1e-3 && Math.abs(o.curU - o.tgtU) < 1e-3 && Math.abs(o.curF - o.tgtF) < 1e-3) {
                o.curR = o.tgtR;
                o.curU = o.tgtU;
                o.curF = o.tgtF;
                if (o.tgtR == 0.0 && o.tgtU == 0.0 && o.tgtF == 0.0) {
                    it.remove();
                    OFFSET_OWNERS.forget(e.getKey());
                    continue;
                }
            }
            sumR += o.curR;
            sumU += o.curU;
            sumF += o.curF;
        }
        if (Math.abs(sumR) < 1e-4 && Math.abs(sumU) < 1e-4 && Math.abs(sumF) < 1e-4) {
            return null;
        }
        return new double[]{sumR, sumU, sumF};
    }

    /** 顿帧：客户端的实体动画、移动插值停 {@code millis} 毫秒（最多 500）。服务端和自己的玩家照常。 */
    public static void hitstop(int millis) {
        var level = Minecraft.getInstance().level;
        if (level == null || millis <= 0) {
            return;
        }
        hitstopUntil = Math.max(hitstopUntil, Util.getMillis() + Math.min(500, millis));
        if (!level.tickRateManager().isFrozen()) {
            level.tickRateManager().setFrozen(true);
            frozeByUs = true;
        }
    }

    private static void add(List<Pulse> list, double amount, double seconds) {
        if (list.size() < 16) {
            list.add(new Pulse(amount, Util.getMillis(), Math.max(1, (long) (seconds * 1000))));
        }
    }

    /** 衰减曲线（先快后慢）的当前总量。 */
    private static double sum(List<Pulse> list, long now) {
        double total = 0;
        for (var it = list.iterator(); it.hasNext(); ) {
            Pulse p = it.next();
            double t = (now - p.start) / (double) p.millis;
            if (t >= 1) {
                it.remove();
                continue;
            }
            total += p.amount * (1 - t) * (1 - t);
        }
        return total;
    }

    @SubscribeEvent
    static void onFov(ViewportEvent.ComputeFov event) {
        if (!FOV.isEmpty()) {
            event.setFOV(event.getFOV() * (1 + sum(FOV, Util.getMillis())));
        }
        if (!SCALES.isEmpty() && event.usedConfiguredFov()) {   // 只缩世界，手的那次不管
            long now = Util.getMillis();
            double dt = Math.min(0.1, Math.max(0, (now - lastFovMillis) / 1000.0));
            lastFovMillis = now;
            double product = 1;
            for (var it = SCALES.entrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                Scale s = e.getValue();
                s.current = s.seconds <= 0 ? s.target : s.target + (s.current - s.target) * Math.exp(-dt * 3 / s.seconds);
                if (Math.abs(s.current - s.target) < 1e-3) {
                    s.current = s.target;
                    if (s.target == 1) {
                        it.remove();
                        SCALE_OWNERS.forget(e.getKey());
                        continue;
                    }
                }
                product *= s.current;
            }
            event.setFOV(event.getFOV() * product);
        } else if (event.usedConfiguredFov()) {
            lastFovMillis = Util.getMillis();
        }
    }

    @SubscribeEvent
    static void onAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!SHAKE.isEmpty()) {
            long now = Util.getMillis();
            double s = sum(SHAKE, now);
            event.setYaw((float) (event.getYaw() + s * Math.sin(now * 0.061)));
            event.setPitch((float) (event.getPitch() + s * Math.sin(now * 0.047 + 1.3)));
            event.setRoll((float) (event.getRoll() + roll + s * 0.6 * Math.sin(now * 0.053 + 2.1)));
        } else if (roll != 0) {
            event.setRoll(event.getRoll() + roll);
        }
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Pre event) {
        if (frozeByUs && Util.getMillis() >= hitstopUntil) {
            var level = Minecraft.getInstance().level;
            if (level != null) {
                level.tickRateManager().setFrozen(false);
            }
            frozeByUs = false;
        }
    }

    /** 引擎用：客户端脚本整套重载前撤掉脚本登记的持续缩放与偏移。 */
    public static void clearScripted() {
        SCALES.clear();
        SCALE_OWNERS.clear();
        OFFSETS.clear();
        OFFSET_OWNERS.clear();
    }

    /** 引擎用：热重载只换了几个脚本时，撤掉被换掉的脚本登记的缩放与偏移。 */
    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        SCALE_OWNERS.purge(stale, SCALES::remove);
        OFFSET_OWNERS.purge(stale, OFFSETS::remove);
    }

    /** 引擎用：换世界时清空。 */
    public static void reset() {
        clearScripted();
        FOV.clear();
        SHAKE.clear();
        roll = 0;
        hitstopUntil = 0;
        frozeByUs = false;
    }
}
