package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.nbt.CompoundTag;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 各种连接能调哪些数、调完怎么设到连接上。数都记在 {@link Joints.Joint#data()} 里，跟着存档，别的脚本也能改了再调 {@link #apply}。 */
public final class Links {
    /** 一个能调的数。{@code step} 是滚一格加多少；{@code times} 时是每格乘多少，从 0 往上先到 {@code first}。 */
    public record Prop(String key, double def, double step, boolean times, double min, double max, double first) {
        public double turn(double v, int notches) {
            for (int i = 0; i < Math.abs(notches); i++) {
                if (!times) v += step * Math.signum(notches);
                else if (notches > 0) v = v < first ? first : v * step;
                else v = v <= first * 1.0001 ? min : v / step;
            }
            return Math.clamp(Math.round(v * 1000) / 1000.0, min, max);
        }
    }

    private static Prop add(String key, double def, double step, double min, double max) {
        return new Prop(key, def, step, false, min, max, 0);
    }

    private static Prop times(String key, double def, double min, double first, double max) {
        return new Prop(key, def, 1.25, true, min, max, first);
    }

    /** 受力超过多少就断，0 是不会断。 */
    private static final Prop BREAK = times("break", 0, 0, 50, 1e6);

    /** 键是种类，{@code mode} 是 0 放开、1 匀速转（走）、2 停在某个位置。 */
    public static final Map<String, List<Prop>> KINDS = new LinkedHashMap<>();

    static {
        KINDS.put("bearing", List.of(add("mode", 0, 1, 0, 2), add("speed", 90, 15, -1440, 1440), add("angle", 0, 5, -180, 180), times("power", 400, 0, 10, 1e6), BREAK));
        KINDS.put("slider", List.of(add("mode", 0, 1, 0, 2), add("speed", 1, 0.25, -20, 20), add("place", 0, 0.25, -32, 32), times("power", 800, 0, 10, 1e6), add("travel", 4, 0.5, 0.5, 32), BREAK));
        KINDS.put("spring", List.of(times("stiff", 60, 0, 1, 1e5), times("damp", 4, 0, 0.1, 1e4), add("length", 2, 0.25, 0, 64), BREAK));
        KINDS.put("damper", List.of(times("damp", 20, 0, 0.1, 1e5), BREAK));
        KINDS.put("torsion", List.of(times("stiff", 150, 0, 1, 1e5), times("damp", 10, 0, 0.1, 1e4), add("angle", 0, 5, -170, 170), BREAK));
        KINDS.put("rope", List.of(add("length", 4, 0.5, 0.5, 128), add("speed", 3, 0.5, 0.5, 20), BREAK));
        KINDS.put("weld", List.of(BREAK));
        KINDS.put("freeze", List.of());
    }

    private Links() {}

    /** 不是这套物品接的，是空串。 */
    public static String kind(Joints.Joint j) {
        return j.data().getString("kit");
    }

    public static double get(CompoundTag data, Prop p) {
        return data.contains(p.key) ? data.getDouble(p.key) : p.def;
    }

    private static double get(Joints.Joint j, String key) {
        for (Prop p : KINDS.get(kind(j))) if (p.key.equals(key)) return get(j.data(), p);
        throw new IllegalArgumentException(key);
    }

    public static <J extends Joints.Joint> J mark(J j, String kind) {
        j.data().putString("kit", kind);
        return j;
    }

    /** 绳子现在放了多长，放、收的时候和想要的长度不一样。 */
    public static double out(Joints.Joint j) {
        return j.data().contains("out") ? j.data().getDouble("out") : get(j, "length");
    }

    public static void apply(Joints.Joint j) {
        String kind = kind(j);
        if (!KINDS.containsKey(kind)) return;   // 别的脚本自己写的种类，装上时设好了
        double most = kind.equals("freeze") ? 0 : get(j, "break");
        j.breakAt(most, most);
        switch (kind) {
            case "bearing" -> {
                var h = (Joints.Hinge) j;
                double power = Math.max(1e-3, get(j, "power"));
                switch ((int) get(j, "mode")) {
                    case 1 -> h.motor(get(j, "speed"), power);
                    case 2 -> h.servo(get(j, "angle"), power * 6, power * 0.6, power);
                    default -> h.release();
                }
            }
            case "slider" -> {
                var c = (Joints.Custom) j;
                double power = Math.max(1e-3, get(j, "power")), far = get(j, "travel");
                c.limits(Joints.Axis.MOVE_X, -far, far);
                switch ((int) get(j, "mode")) {
                    case 1 -> c.motor(Joints.Axis.MOVE_X, get(j, "speed"), power);
                    case 2 -> c.spring(Joints.Axis.MOVE_X, Math.clamp(get(j, "place"), -far, far), power * 4, power * 0.4, power);
                    default -> c.release(Joints.Axis.MOVE_X);
                }
            }
            case "spring" -> ((Joints.Rope) j).spring(get(j, "length"), get(j, "stiff"), get(j, "damp"), 1e6);
            case "damper" -> ((Joints.Rope) j).spring(0, 0, get(j, "damp"), 1e6);
            case "torsion" -> ((Joints.Hinge) j).servo(get(j, "angle"), get(j, "stiff"), get(j, "damp"), 1e6);
            case "rope" -> ((Joints.Rope) j).range(0, out(j));
            default -> {}
        }
    }

    /** 绞盘：每刻放一点、收一点。到了返回 false。 */
    public static boolean wind(Joints.Joint j) {
        double now = out(j), want = get(j, "length"), step = get(j, "speed") * 0.05;
        if (Math.abs(now - want) < 1e-6) return false;
        now += Math.clamp(want - now, -step, step);
        // 收的时候太重了拉不动，就等着，不硬拽
        if (now < want || ((Joints.Rope) j).length() < now + step * 2 + 0.05) {
            j.data().putDouble("out", now);
            ((Joints.Rope) j).range(0, now);
        }
        return true;
    }

    /** 冻住它的那个连接，没冻是 null。 */
    public static Joints.Joint frozen(RigidBody body) {
        for (var j : Joints.of(body)) if (kind(j).equals("freeze")) return j;
        return null;
    }
}
