package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.air.Aero;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import net.minecraft.world.phys.Vec3;

/**
 * 装在物体上的一片翼面：机翼、尾翼、副翼、桨叶、船舵。一格厚的方块平板自己就是机翼，不用写；这个给模型零件和要转的舵面用。
 * 升力随迎角变大，太陡就失速；越高空气越稀，升力越小。
 */
public interface Wing extends Handle {
    /**
     * @param at      翼面中心，物体自己的坐标
     * @param up      翼面朝上的方向
     * @param forward 翼面朝前的方向，和 up 垂直
     * @param span    左右多长
     * @param chord   前后多宽
     */
    static Wing add(ScriptBase owner, RigidBody body, Vec3 at, Vec3 up, Vec3 forward, double span, double chord) {
        return Aero.wing(owner, (BodyBase) body, at, up, forward, span, chord);
    }

    /**
     * 自己算翼面的力用（螺旋桨的桨叶、风车）：升力系数、阻力系数。{@code angle} 是迎角（弧度），{@code aspect} 是长宽比。
     * 力 = 系数 × 0.5 × {@link #air} × 速度² × 面积，升力垂直于来流、阻力顺着来流。升力的正负自己按迎角定。
     */
    record Foil(double lift, double drag) {}

    static Foil foil(double angle, double aspect) {
        double[] c = Aero.foil(angle, aspect);
        double plate = 1.2 * Math.abs(Math.sin(angle)) * c[2];
        return new Foil(c[0] + plate * Math.cos(angle), c[1] + 0.02 + plate * Math.abs(Math.sin(angle)));
    }

    /** 这个高度的空气有多重（每格），服务端设置「空气」关掉时是 0。 */
    static double air(net.minecraft.world.level.Level level, double y) {
        return com.gaodynasty.gdynworld.internal.config.GdynServerConfig.airWeight() * Aero.thin(level, y);
    }

    /** 绕着左右那根轴转多少弧度，正的是前缘抬起来。 */
    void deflect(double angle);

    double deflection();

    /** 翼面中心现在的世界坐标。 */
    Vec3 at();

    /** 上一刻的迎角，弧度。 */
    double angle();

    boolean stalled();

    /** 上一刻受的力，世界方向。 */
    Vec3 force();
}
