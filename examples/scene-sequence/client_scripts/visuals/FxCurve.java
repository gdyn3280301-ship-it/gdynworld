package visuals;

import java.util.Arrays;

/** Normalized time in, scalar out. A lambda can also provide a custom easing function. */
@FunctionalInterface
public interface FxCurve {
    double at(double t);

    static FxCurve linear(double... keys) { return keys(false, keys); }
    static FxCurve smooth(double... keys) { return keys(true, keys); }

    private static FxCurve keys(boolean smooth, double[] keys) {
        if (keys.length < 4 || keys.length % 2 != 0) throw new IllegalArgumentException("time/value pairs");
        double[] times = new double[keys.length / 2], values = new double[times.length];
        for (int i = 0; i < times.length; i++) {
            double t = times[i] = keys[i * 2];
            values[i] = keys[i * 2 + 1];
            if (!(t >= 0 && t <= 1) || i > 0 && t <= times[i-1] || !Double.isFinite(values[i]))
                throw new IllegalArgumentException("invalid key " + i);
        }
        return t -> {
            if (!Double.isFinite(t)) throw new IllegalArgumentException("time");
            int i = Arrays.binarySearch(times, t);
            if (i >= 0) return values[i];
            int right = -i - 1;
            if (right == 0) return values[0];
            if (right == times.length) return values[right-1];
            double u = (t - times[right-1]) / (times[right] - times[right-1]);
            if (smooth) u = u*u*(3 - 2*u);
            return values[right-1]*(1-u) + values[right]*u;
        };
    }

    static int argb(int from, int to, double amount) {
        double t = Math.clamp(amount, 0, 1);
        int result = 0;
        for (int s = 0; s < 32; s += 8) {
            int a = from >>> s & 255, b = to >>> s & 255;
            result |= (int)Math.round(a + (b-a)*t) << s;
        }
        return result;
    }
}
