package com.gaodynasty.gdynworld.internal.fx;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个效果（纯数据，可以同步给客户端）：几层图形叠在一起，每层随时间变大小、透明度、转动。
 * 地上的效果（放技能的扩散菱形、点地标记）画在地面上，以格为单位；屏幕上的（准星）以像素为单位。
 * {@code loop} 为 true 时一直循环（准星用），否则播完就没了。
 */
public record FxDef(List<Layer> layers, boolean loop) {
    /**
     * 一层图形。{@code points} 是线段端点（x1,y1,x2,y2,...），在 -1～1 的单位方块里，乘上大小就是实际尺寸。
     * {@code color} 是 0 时用播放时给的颜色。时间单位都是毫秒。
     */
    public record Layer(float[] points, float sizeFrom, float sizeTo, float alphaFrom, float alphaTo,
                        int delay, int duration, float spin, int color, float thickness) {
        static final StreamCodec<RegistryFriendlyByteBuf, Layer> CODEC = StreamCodec.of(
                (buf, l) -> {
                    buf.writeVarInt(l.points.length);
                    for (float p : l.points) {
                        buf.writeFloat(p);
                    }
                    buf.writeFloat(l.sizeFrom);
                    buf.writeFloat(l.sizeTo);
                    buf.writeFloat(l.alphaFrom);
                    buf.writeFloat(l.alphaTo);
                    buf.writeVarInt(l.delay);
                    buf.writeVarInt(l.duration);
                    buf.writeFloat(l.spin);
                    buf.writeInt(l.color);
                    buf.writeFloat(l.thickness);
                },
                buf -> {
                    int n = Math.min(buf.readVarInt(), 512);
                    float[] pts = new float[n];
                    for (int i = 0; i < n; i++) {
                        pts[i] = buf.readFloat();
                    }
                    return new Layer(pts, buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                            buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readInt(), buf.readFloat());
                });

        /** 这一层在第 {@code ms} 毫秒时的进度 0～1（还没开始是负数，已经结束大于 1）。 */
        public float progress(long ms, boolean loop) {
            long t = ms - delay;
            if (loop && duration > 0) {
                t = Math.floorMod(t, (long) duration);
            }
            return duration <= 0 ? 0 : t / (float) duration;
        }
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, FxDef> CODEC = StreamCodec.composite(
            Layer.CODEC.apply(ByteBufCodecs.list(32)), FxDef::layers,
            ByteBufCodecs.BOOL, FxDef::loop,
            FxDef::new);

    /** 整个效果播完要多久（毫秒）。 */
    public int length() {
        int max = 0;
        for (Layer l : layers) {
            max = Math.max(max, l.delay + l.duration);
        }
        return max;
    }

    // ---- 内置图形（单位方块里的线段） ----

    public static float[] ring(int segments) {
        float[] out = new float[segments * 4];
        for (int i = 0; i < segments; i++) {
            double a0 = Math.PI * 2 * i / segments, a1 = Math.PI * 2 * (i + 1) / segments;
            out[i * 4] = (float) Math.cos(a0);
            out[i * 4 + 1] = (float) Math.sin(a0);
            out[i * 4 + 2] = (float) Math.cos(a1);
            out[i * 4 + 3] = (float) Math.sin(a1);
        }
        return out;
    }

    public static float[] diamond() {
        return new float[] {1, 0, 0, 1, 0, 1, -1, 0, -1, 0, 0, -1, 0, -1, 1, 0};
    }

    public static float[] square() {
        return new float[] {-1, -1, 1, -1, 1, -1, 1, 1, 1, 1, -1, 1, -1, 1, -1, -1};
    }

    /** 十字，中间留一点空。 */
    public static float[] cross() {
        return new float[] {-1, 0, -0.3F, 0, 0.3F, 0, 1, 0, 0, -1, 0, -0.3F, 0, 0.3F, 0, 1};
    }

    /** 四个角括号。 */
    public static float[] brackets() {
        float l = 0.45F;
        List<Float> p = new ArrayList<>();
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sy = -1; sy <= 1; sy += 2) {
                p.add((float) sx); p.add((float) sy); p.add(sx * (1 - l)); p.add((float) sy);
                p.add((float) sx); p.add((float) sy); p.add((float) sx); p.add(sy * (1 - l));
            }
        }
        float[] out = new float[p.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = p.get(i);
        }
        return out;
    }

    /** 向下的箭头（屏幕上 y 向下）。 */
    public static float[] arrow() {
        return new float[] {0, -1, 0, 0.6F, -0.5F, 0.1F, 0, 0.6F, 0.5F, 0.1F, 0, 0.6F};
    }

    /** 中心一个点（一条很短的线）。 */
    public static float[] dot() {
        return new float[] {0, 0, 0.001F, 0};
    }
}
