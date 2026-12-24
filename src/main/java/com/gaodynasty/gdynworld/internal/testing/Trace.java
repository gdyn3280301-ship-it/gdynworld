package com.gaodynasty.gdynworld.internal.testing;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/** 每刻记一行数，写成 CSV。 */
public final class Trace {
    private record Source(int column, int width, Supplier<double @Nullable []> read) {}

    private final List<String> columns = new ArrayList<>(List.of("tick"));
    private final List<Source> sources = new ArrayList<>();
    private final List<double[]> rows = new ArrayList<>();
    private final List<String> peaks = new ArrayList<>();
    private final int most;

    public Trace() {
        this(20000);
    }

    /** 只留最后 {@code most} 行。 */
    public Trace(int most) {
        this.most = most;
    }

    /** {@code read} 返回 null = 东西已经没了，这几格留空。 */
    public void add(String name, String[] parts, Supplier<double @Nullable []> read) {
        int at = columns.size();
        for (String p : parts) {
            String c = p.isEmpty() ? name : name + "." + p;
            if (columns.contains(c)) throw new IllegalArgumentException("Already tracking " + c);
            columns.add(c);
        }
        sources.add(new Source(at, parts.length, read));
    }

    /** 失败时列出这一列的最大绝对值。 */
    public void peak(String column) {
        peaks.add(column);
    }

    public void sample(long tick) {
        if (sources.isEmpty()) return;
        double[] row = new double[columns.size()];
        Arrays.fill(row, Double.NaN);
        row[0] = tick;
        for (Source s : sources) {
            double[] v = s.read.get();
            if (v != null) System.arraycopy(v, 0, row, s.column, s.width);
        }
        if (rows.size() >= most) rows.removeFirst();
        rows.add(row);
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    /** 「名字 最大 值（第几刻）」。 */
    public List<String> peakLines() {
        var out = new ArrayList<String>();
        for (String name : peaks) {
            int c = columns.indexOf(name);
            double best = -1;
            long at = 0;
            for (double[] r : rows) if (c < r.length && Math.abs(r[c]) > best) {
                best = Math.abs(r[c]);
                at = (long) r[0];
            }
            if (best >= 0) out.add(String.format(Locale.ROOT, "%s peak %.4g at tick %d", name, best, at));
        }
        return out;
    }

    public String csv() {
        var out = new StringBuilder(String.join(",", columns)).append('\n');
        for (double[] r : rows) {
            for (int i = 0; i < columns.size(); i++) {
                if (i > 0) out.append(',');
                if (i < r.length && !Double.isNaN(r[i])) out.append(r[i] == Math.rint(r[i]) && Math.abs(r[i]) < 1e12 ? Long.toString((long) r[i]) : String.format(Locale.ROOT, "%.4f", r[i]));
            }
            out.append('\n');
        }
        return out.toString();
    }
}
