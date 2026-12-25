package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Decor;
import com.gaodynasty.gdynworld.internal.client.physics.DecorWorld;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 客户端脚本用的装饰物体（{@link Decor}）：拿得到把手，可以自己画、连成一串、推一下。只影响这台电脑的画面。
 */
public final class ClientDecor {
    private ClientDecor() {}

    /** {@code pose} 已经放到物体的原点、转好了方向；按格画就行。 */
    public interface Painter {
        void paint(PoseStack pose, MultiBufferSource buffers, int light);
    }

    /** 一块。没了以后各方法都不做事。 */
    public interface Piece {
        boolean active();

        /** 画面上的位置，{@code partial} 传 {@code draw.partialTick()}。 */
        Colliders.Pose pose(float partial);

        Vec3 velocity();

        boolean asleep();

        /** 在世界坐标的一点上给一下冲量（质量 × 格/秒）。 */
        void push(Vec3 impulse, Vec3 at);

        /** 不再自己动，听摆布：每刻调一次，画面上平滑挪过去。 */
        void place(Colliders.Pose pose);

        void remove();
    }

    /** 还在进世界、玩家把数量设成 0 时返回 null。 */
    public static @Nullable Piece spawn(Decor what, Colliders.Pose at) {
        return DecorWorld.spawn(what, at, null);
    }

    public static @Nullable Piece spawn(Decor what, Colliders.Pose at, Painter painter) {
        return DecorWorld.spawn(what, at, painter);
    }

    /**
     * 用球关节连起来，两块之间不再碰撞。{@code axis} 是这一节伸出去的方向（胳膊就是从肩指向手），世界坐标。
     *
     * @param swing 往旁边最多歪多少度
     * @param twist 绕自己最多拧多少度
     * @param stiff 关节有多紧，0 是完全松的，1 左右像人的关节
     */
    public static void join(Piece a, Piece b, Vec3 at, Vec3 axis, double swing, double twist, double stiff) {
        DecorWorld.join(a, b, at, axis, swing, twist, stiff);
    }

    /** 附近的装饰物体被炸了一下；{@code speed} 是正中心的东西飞多快。 */
    public static void blast(Vec3 center, double radius, double speed) {
        DecorWorld.blast(center, radius, speed);
    }

    /** 现在有多少块。 */
    public static int count() {
        return DecorWorld.count();
    }

    /**
     * 生物身上能单独活动的一节：头、身子、一条胳膊，连着外层皮肤、盔甲和手里的东西。
     *
     * @param at    这一节的原点（转轴）和朝向，世界坐标
     * @param box   这一节有多大，在它自己的坐标里
     * @param paint 单独画这一节
     */
    public record Limb(Colliders.Pose at, AABB box, Painter paint) {}

    /**
     * 把生物现在的样子拆成一节一节，第一节是身子，别的都连在它上面。什么模型都行（原版、别的模组的），画的是这一刻的样子，之后不再跟着变。
     * 用 GLB 模型的、看不见的拆不了，返回空的。画一遍整个生物那么费，别每刻调。
     */
    public static List<Limb> limbs(LivingEntity entity) {
        return com.gaodynasty.gdynworld.internal.client.physics.LimbCapture.take(entity);
    }
}
