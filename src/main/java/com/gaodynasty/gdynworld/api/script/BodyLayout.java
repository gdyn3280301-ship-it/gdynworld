package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.nbt.CompoundTag;

import java.util.List;

/**
 * 多体节的排法（适配器）：决定 NPC 身上有哪几节、每一刻每节放在哪。NPC 本体（它自己的碰撞箱、寻路、移动）是头，
 * 节是挂在它身上的原版部件（NeoForge {@code PartEntity}，{@code isMultipartEntity()} / {@code getParts()}），和末影龙一样：
 * 剑、箭、爆炸、准星都能打中某一节，伤害转给本体；不单独存档、不单独同步，服务端和客户端各自按同一个排法算位置。
 * <p>
 * 内置两种（{@link NpcBody#chain}、{@link NpcBody#fixed}）。自己写一种：实现这个接口，用 {@link NpcBody#register} 按种类登记工厂
 * （服务端脚本和客户端脚本都要登记同一个种类，客户端准星、近战判定靠它；客户端没登记时按直线链排）。
 * 每刻两端各调一次 {@link #place}，开销按节数线性。
 */
public interface BodyLayout {
    /** 一节：名字（受伤时告诉钩子打中了哪节）、碰撞箱宽高（格）、受伤倍率（1 = 原样转给本体，0 = 打不疼，2 = 弱点）。 */
    record Segment(String name, float width, float height, float damage) {}

    /** 一节这一刻的位置和朝向（{@link #place} 写）。 */
    final class Pose {
        public double x, y, z;
        public float yaw, pitch;

        public void set(double x, double y, double z, float yaw, float pitch) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }

    /** 按参数造一个排法（每个 NPC 一个，可以有自己的状态）。 */
    @FunctionalInterface
    interface Factory {
        BodyLayout create(CompoundTag params);
    }

    /** 有哪几节（造好以后不变；要改节数就重新 {@link NpcBody#set}）。 */
    List<Segment> segments();

    /**
     * 每刻放一次：{@code trail} 是本体走过的路（从现在往回量距离取点），{@code out[i]} 写第 i 节的位置朝向（脚下中心）。
     * 两端都会调：只用两边都有的东西（位置、朝向、走过的路、同步过的数据），别用随机数。
     */
    void place(GdynNpc npc, BodyTrail trail, Pose[] out);

    /** 走过的路至少要记多长（格）。默认按节数估。 */
    default double trailLength() {
        return segments().size() * 2.0 + 4;
    }
}
