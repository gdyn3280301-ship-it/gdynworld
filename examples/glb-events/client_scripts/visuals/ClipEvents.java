package visuals;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** 每个挂载 ID 独立建一份。时间来自实际播放相位，不能用当前速率反算。 */
public final class ClipEvents<A> {
    @FunctionalInterface public interface Sink<A> {
        void accept(A actor, String clip, int marker);
    }

    private static final class Cursor {
        String clip;
        long sequence;
        boolean looping;
        double time, duration, seconds;
    }

    private final Map<A, Cursor> cursors = new WeakHashMap<>();
    private final Map<String, double[]> tracks = new HashMap<>();
    private final int budget;
    private final double maxGap;
    private final Sink<A> sink;

    public ClipEvents(int budget, double maxGap, Sink<A> sink) {
        if (budget < 1 || budget > 64 || !(maxGap > 0 && Double.isFinite(maxGap)))
            throw new IllegalArgumentException("Invalid event budget or gap");
        this.budget = budget;
        this.maxGap = maxGap;
        this.sink = java.util.Objects.requireNonNull(sink);
    }

    /** 归一化标记按升序排列，范围 (0, 1]。1 表示片段末尾。 */
    public ClipEvents<A> track(String clip, double... markers) {
        if (clip.isBlank() || markers.length == 0 || markers.length > 256)
            throw new IllegalArgumentException("Invalid clip or marker count");
        double previous = 0;
        for (double marker : markers) {
            if (!(marker > previous && marker <= 1))
                throw new IllegalArgumentException("Expected increasing markers in (0, 1]");
            previous = marker;
        }
        tracks.put(clip, markers.clone());
        return this;
    }

    public void clear() { cursors.clear(); }
    public void forget(A actor) { cursors.remove(actor); }

    // 已经过的标记总数。直接跳过整圈，再二分查找零头。
    private static long passed(double[] marks, double cycles) {
        long whole = (long) cycles;
        int lo = 0, hi = marks.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (whole + marks[mid] <= cycles) lo = mid + 1;
            else hi = mid;
        }
        return whole * marks.length + lo;
    }

    public void sample(A actor, String clip, double seconds, double duration,
                       boolean looping, long sequence, double time) {
        double[] marks = tracks.get(clip);
        if (marks == null || !(duration > 0 && Double.isFinite(duration)) ||
                !(seconds >= 0 && seconds / duration < 0x1.0p48) || !Double.isFinite(time)) {
            forget(actor);
            return;
        }
        Cursor c = cursors.computeIfAbsent(actor, ignored -> new Cursor());
        double current = looping ? seconds : Math.min(seconds, duration);
        boolean same = clip.equals(c.clip) && c.sequence == sequence && c.looping == looping &&
                c.duration == duration && time >= c.time && time - c.time <= maxGap;
        if (same && time == c.time) return;
        double previous = c.seconds;
        c.time = time;
        c.seconds = current;
        c.duration = duration;
        c.clip = clip;
        c.looping = looping;
        c.sequence = sequence;
        if (!same || current <= previous) return;
        long first = passed(marks, previous / duration);
        long end = passed(marks, current / duration);
        for (long index = Math.max(first, end - budget); index < end; index++)
            sink.accept(actor, clip, (int) (index % marks.length));
    }
}
