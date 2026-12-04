package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.fx.FxDef;
import com.gaodynasty.gdynworld.internal.fx.FxLibrary;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 效果库：放技能时的扩散菱形、点地标记、瞄准准星都是这里的「效果」，脚本可以直接用，也可以自己做新的。
 * <pre>{@code
 * // 定义一个（在 onAttach 之类的地方，定义一次就会同步给所有玩家）
 * Fx.define("Mine:shockwave", Fx.create()
 *         .ring().size(0.5F, 5).alpha(1, 0).time(0, 500)                 // 一圈快速扩大的环
 *         .diamond().size(1, 3).alpha(0.8F, 0).time(150, 600).spin(90));  // 晚一点出来、边转边变大的菱形
 *
 * Fx.on(npc, "Mine:shockwave", 0xFFFF453A);        // 在 NPC 脚下播（跟着它走）
 * Fx.at(level, pos, Fx.BURST, 0);                  // 在一个点播内置的「爆开」
 *
 * @Effect(castFx = "Mine:shockwave", reticle = Fx.RETICLE_CIRCLE)   // 技能放出来时、瞄准时用哪个
 * }</pre>
 * 地上的效果以「格」为单位，屏幕上的（准星）以「像素」为单位。颜色给 0 时用播放时给的颜色（技能的颜色）。
 */
public final class Fx {
    /** 内置：放技能时两圈扩散的菱形。 */
    public static final String CAST = FxLibrary.CAST;
    /** 内置：点地时一个收缩的方框。 */
    public static final String PING = FxLibrary.PING;
    /** 内置：爆开（扩大的环 + 转着的方框）。 */
    public static final String BURST = FxLibrary.BURST;
    /** 内置准星：角括号（默认）、圆圈、十字、菱形、箭头。 */
    public static final String RETICLE_BRACKETS = FxLibrary.RETICLE_BRACKETS;
    public static final String RETICLE_CIRCLE = FxLibrary.RETICLE_CIRCLE;
    public static final String RETICLE_CROSS = FxLibrary.RETICLE_CROSS;
    public static final String RETICLE_DIAMOND = FxLibrary.RETICLE_DIAMOND;
    public static final String RETICLE_ARROW = FxLibrary.RETICLE_ARROW;

    private Fx() {}

    public static Builder create() {
        return new Builder();
    }

    /** 登记一个效果（id 建议「脚本名:名字」）。同一个 id 再定义就替换。重载脚本时清空，脚本会重新定义。 */
    public static void define(String id, Builder fx) {
        FxLibrary.define(id, fx.build());
    }

    /** 在实体脚下播（跟着它走）。 */
    public static void on(Entity entity, String id, int color) {
        FxLibrary.playOn(entity, id, color);
    }

    /** 在一个点播。 */
    public static void at(ServerLevel level, Vec3 pos, String id, int color) {
        FxLibrary.playAt(level, pos, id, color);
    }

    /** 不登记、直接播一段效果。 */
    public static void on(Entity entity, Builder fx, int color) {
        FxLibrary.playOn(entity, fx.build(), color);
    }

    public static void at(ServerLevel level, Vec3 pos, Builder fx, int color) {
        FxLibrary.playAt(level, pos, fx.build(), color);
    }

    /**
     * 一层一层地写效果：先选一个图形（开始新的一层），再设置这一层的大小、透明度、时间、转动、颜色、粗细。
     * 默认：大小 1→1，透明度 1→0，0 毫秒开始，持续 600 毫秒，不转，用播放时的颜色，粗细 0.08（地上，格；屏幕上用 1）。
     */
    public static final class Builder {
        private final List<FxDef.Layer> layers = new ArrayList<>();
        private float[] points;
        private float sizeFrom = 1, sizeTo = 1, alphaFrom = 1, alphaTo = 0, spin, thickness = 0.08F;
        private int delay, duration = 600, color;
        private boolean loop;

        private Builder shape(float[] pts) {
            flush();
            points = pts;
            sizeFrom = 1;
            sizeTo = 1;
            alphaFrom = 1;
            alphaTo = 0;
            spin = 0;
            delay = 0;
            duration = 600;
            color = 0;
            thickness = 0.08F;
            return this;
        }

        private void flush() {
            if (points != null) {
                layers.add(new FxDef.Layer(points, sizeFrom, sizeTo, alphaFrom, alphaTo, delay, duration, spin, color, thickness));
                points = null;
            }
        }

        public Builder ring() {
            return shape(FxDef.ring(32));
        }

        public Builder diamond() {
            return shape(FxDef.diamond());
        }

        public Builder square() {
            return shape(FxDef.square());
        }

        public Builder cross() {
            return shape(FxDef.cross());
        }

        public Builder brackets() {
            return shape(FxDef.brackets());
        }

        public Builder arrow() {
            return shape(FxDef.arrow());
        }

        public Builder dot() {
            return shape(FxDef.dot());
        }

        /** 自己画的图形：线段端点 x1,y1,x2,y2,...（在 -1～1 的方块里）。 */
        public Builder lines(float... points) {
            return shape(points.clone());
        }

        /** 大小从多少变到多少（地上是格，屏幕上是像素，指图形的半径）。 */
        public Builder size(float from, float to) {
            sizeFrom = from;
            sizeTo = to;
            return this;
        }

        /** 透明度从多少变到多少（0～1）。 */
        public Builder alpha(float from, float to) {
            alphaFrom = from;
            alphaTo = to;
            return this;
        }

        /** 第几毫秒开始，持续多少毫秒。 */
        public Builder time(int delayMs, int durationMs) {
            delay = delayMs;
            duration = durationMs;
            return this;
        }

        /** 每秒转多少度。 */
        public Builder spin(float degreesPerSecond) {
            spin = degreesPerSecond;
            return this;
        }

        /** 这一层固定用这个颜色（ARGB），不跟着播放时的颜色。 */
        public Builder color(int argb) {
            color = argb;
            return this;
        }

        /** 线的粗细（地上是格，屏幕上是像素）。 */
        public Builder thickness(float t) {
            thickness = t;
            return this;
        }

        /** 一直循环播放（准星用）。 */
        public Builder loop() {
            loop = true;
            return this;
        }

        public FxDef build() {
            flush();
            return new FxDef(List.copyOf(layers), loop);
        }
    }
}
