package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.asset.GlbControllers;
import net.minecraft.world.entity.LivingEntity;

/** 客户端 GLB 挂载动画。init 时按 ScriptModel.id 注册，随脚本重载撤销。 */
@FunctionalInterface
public interface GlbAnimation {
    /** 主视图实际采样。seconds 是未取模的片段秒数，time 是实体游戏秒数。 */
    record Sample(String clip, double seconds, double duration, double rate,
                  boolean looping, long sequence, double time) {}

    @FunctionalInterface
    interface Observer {
        void sample(LivingEntity entity, Sample sample);
    }

    /** 与控制器独立，可同时观察同一 ID。渲染时只记录事件，修改世界的工作放到 tick。 */
    static void observe(String id, Observer observer) {
        GlbControllers.observe(id, observer);
    }

    static void register(String id, GlbAnimation controller) {
        GlbControllers.register(id, controller);
    }

    /** 只读实体并填写本次采样，不能保存 out。一个游戏时刻可有多个视图。 */
    void sample(LivingEntity entity, Control out);

    interface Control {
        /** 实际水平位移，格/秒。传送等异常速度由脚本自行限幅。 */
        double speed();
        /** 原版头部相对身体的角度，单位度。 */
        double yaw();
        double pitch();
        /** 在动画混合结果上叠加局部 Z·Y·X 旋转，单位度。每次采样最多 32 次。 */
        void rotateNode(String node, double x, double y, double z);
        /** 仅对手掌挂载生效。在手掌局部坐标中转动整个挂件，单位度。 */
        void wrist(double x, double y, double z);
        /** 当前基础动作的绝对倍率 0..8，0 停在当前相位。 */
        void rate(double multiplier);
        /** 替换基础循环。不存在的 clip 保留原配置。 */
        void loop(String clip, double rate);
        /** 相同 clip 和事件编号只触发一次，换编号可重播。结束后自动回到基础循环。 */
        void once(String clip, double rate, long event);
        /** 从头播放并停在末帧，直到脚本不再请求 hold。 */
        void hold(String clip, double rate, long event);
        /** 取消正在播放的单次动作。 */
        void cancel();
        /** GLB 局部 Y/X 轴叠加原版头部转角。权重可为负，每次采样最多 8 个节点。 */
        void followHead(String node, double yawWeight, double pitchWeight);
    }
}
