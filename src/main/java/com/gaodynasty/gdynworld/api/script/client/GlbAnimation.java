package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.asset.GlbControllers;
import net.minecraft.world.entity.LivingEntity;

/** 客户端 GLB 挂载动画。init 时按 ScriptModel.id 注册，随脚本重载撤销。 */
@FunctionalInterface
public interface GlbAnimation {
    /** 按当前 LOD 顺序匹配第一个可旋转节点。建议在脚本初始化时构造并复用。 */
    record Target(java.util.List<String> names) {
        public Target(String... names) { this(java.util.List.of(names)); }
        public Target {
            names=java.util.List.copyOf(names);
            if(names.isEmpty() || names.size()>16) throw new IllegalArgumentException("Expected 1..16 GLB node names");
            for(String name:names) if(name.isBlank() || name.length()>128)
                throw new IllegalArgumentException("Invalid GLB node name");
        }
    }
    /** ADD 在当前局部旋转之后追加，REST 从当前旋转混合到静止姿态加指定角度。 */
    enum Blend { ADD, REST }
    /** 主视图实际采样。seconds 是未取模的片段秒数，time 是实体游戏秒数。 */
    record Sample(String clip, double seconds, double duration, double rate,
                  boolean looping, long sequence, double time, java.util.List<Marker> markers) {}

    /** 文件里给这个片段打的标记，at 是归一化的位置 0..1，按先后排好。 */
    record Marker(String name, double at) {}

    @FunctionalInterface
    interface Events {
        void at(LivingEntity entity, String clip, String event);
    }

    @FunctionalInterface
    interface Observer {
        void sample(LivingEntity entity, Sample sample);
    }

    /** 与控制器独立，可同时观察同一 ID。渲染时只记录事件，修改世界的工作放到 tick。 */
    static void observe(String id, Observer observer) {
        GlbControllers.observe(id, observer);
    }

    /**
     * 听动画里打的标记：落脚、挥到位、开火。标记写在 GLB 文件里（动画的 extras.lorderaEvents，Blender 插件从动作标记导出），这里只管名字。
     * 变速、暂停、跳帧、循环跨圈、远近换档都按实际播放位置算，一次不多一次不少；跳得太多只补最近 8 个，离开画面半秒以上的不补。
     * 只有主画面算，阴影和镜片不会重复触发。在客户端刻里回调，可以直接放声音、粒子。只管表现，伤害这些在服务端算。
     */
    static void events(String id, Events listener) {
        GlbControllers.events(id, listener);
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
        /** 在动画混合结果上叠加局部 Z·Y·X 旋转，单位度。与 pose 共用每次采样 256 次预算。 */
        void rotateNode(String node, double x, double y, double z);
        /** 按调用顺序执行，角度同 rotateNode，权重 0..1。未匹配的目标跳过。 */
        void pose(Target target, Blend blend, double weight, double x, double y, double z);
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
