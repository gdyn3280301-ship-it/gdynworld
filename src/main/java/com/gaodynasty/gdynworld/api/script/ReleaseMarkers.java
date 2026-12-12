package com.gaodynasty.gdynworld.api.script;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * 技能落点标记：玩家还在选的时候，地上画「这招会落在哪」。写在选择树上（{@code SelectionSpec.markers(...)}），
 * 跟着选择树一起发给客户端；客户端每帧按已经选好的参数算位置，跟着的单位按插值位置画（不用每帧问服务端）。
 * <ul>
 *   <li>{@link #at}：选好的点（{@code Select.point}）上画，固定；</li>
 *   <li>{@link #follow}：选好的每个单位脚下各画一个，跟着走；</li>
 *   <li>{@link #averageOf}：选好的那些单位的平均位置画一个，跟着变（黑洞落在几个人中间）；</li>
 *   <li>{@link #casters}：每个发动者脚下画一个（原地释放的范围招）。</li>
 * </ul>
 * 每一项可以 {@code .when(模式节点, 值)} 只在某个分支画、{@code .needs(n)} 选够 n 个才画、{@code .radius / .color} 改样子。
 * <pre>{@code
 * SelectionSpec.root().then(Select.mode("mode").branch("enemy", Select.units("targets").exactly(5)))
 *         .markers(ReleaseMarkers.of(ReleaseMarkers.averageOf("targets").needs(5).radius(3)));
 * }</pre>
 */
public final class ReleaseMarkers {
    public enum Kind { AT, FOLLOW, AVERAGE, CASTERS }

    /** 一项标记。 */
    public record Mark(Kind kind, String arg, String whenArg, String whenValue, int needs, float radius, int color) {
        public Mark when(String modeArg, String value) {
            return new Mark(kind, arg, modeArg, value, needs, radius, color);
        }

        /** 选够 {@code n} 个才画。 */
        public Mark needs(int n) {
            return new Mark(kind, arg, whenArg, whenValue, Math.max(0, n), radius, color);
        }

        public Mark radius(float r) {
            return new Mark(kind, arg, whenArg, whenValue, needs, Math.max(0.1F, r), color);
        }

        /** 颜色（ARGB；0 = 技能的颜色）。 */
        public Mark color(int argb) {
            return new Mark(kind, arg, whenArg, whenValue, needs, radius, argb);
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("k", kind.name());
            t.putString("a", arg);
            t.putString("wa", whenArg);
            t.putString("wv", whenValue);
            t.putInt("n", needs);
            t.putFloat("r", radius);
            t.putInt("c", color);
            return t;
        }

        static Mark load(CompoundTag t) {
            Kind k;
            try {
                k = Kind.valueOf(t.getString("k"));
            } catch (IllegalArgumentException e) {
                k = Kind.AT;
            }
            return new Mark(k, t.getString("a"), t.getString("wa"), t.getString("wv"), t.getInt("n"), t.getFloat("r"), t.getInt("c"));
        }
    }

    private static final ReleaseMarkers NONE = new ReleaseMarkers(List.of());
    private final List<Mark> marks;

    private ReleaseMarkers(List<Mark> marks) {
        this.marks = List.copyOf(marks);
    }

    public static ReleaseMarkers none() {
        return NONE;
    }

    public static ReleaseMarkers of(Mark... marks) {
        return new ReleaseMarkers(List.of(marks));
    }

    public static Mark at(String pointArg) {
        return new Mark(Kind.AT, pointArg, "", "", 0, 1.0F, 0);
    }

    public static Mark follow(String unitsArg) {
        return new Mark(Kind.FOLLOW, unitsArg, "", "", 0, 1.0F, 0);
    }

    public static Mark averageOf(String unitsArg) {
        return new Mark(Kind.AVERAGE, unitsArg, "", "", 0, 1.0F, 0);
    }

    public static Mark casters() {
        return new Mark(Kind.CASTERS, "", "", "", 0, 1.0F, 0);
    }

    public List<Mark> marks() {
        return marks;
    }

    public boolean isEmpty() {
        return marks.isEmpty();
    }

    public ListTag save() {
        ListTag l = new ListTag();
        marks.forEach(m -> l.add(m.save()));
        return l;
    }

    public static ReleaseMarkers load(ListTag l) {
        if (l.isEmpty()) {
            return NONE;
        }
        List<Mark> out = new ArrayList<>(l.size());
        for (int i = 0; i < l.size(); i++) {
            out.add(Mark.load(l.getCompound(i)));
        }
        return new ReleaseMarkers(out);
    }

    static ReleaseMarkers load(CompoundTag spec) {
        return spec.contains("markers") ? load(spec.getList("markers", Tag.TAG_COMPOUND)) : NONE;
    }
}
