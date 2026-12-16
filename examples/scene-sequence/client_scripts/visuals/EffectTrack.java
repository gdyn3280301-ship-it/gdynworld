package visuals;

import com.gaodynasty.gdynworld.api.script.client.ClientPart;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import com.gaodynasty.gdynworld.api.script.client.EffectTimeline;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** One independently replaceable track per field. All callbacks run on the client thread. */
public final class EffectTrack extends ClientPart {
    @FunctionalInterface public interface Layer {
        void draw(WorldDraw draw, double progress);
    }

    public static final class Clip {
        private record Span(double from, double to, Layer layer) {}
        private final ArrayList<Span> layers = new ArrayList<>();
        public final EffectTimeline timeline = new EffectTimeline();
        private final ArrayDeque<Runnable> cleanup = new ArrayDeque<>();
        private boolean ended;
        private double elapsed;
        public double elapsed() { return elapsed; }

        /** Seconds on this clip. Unlike timeline events these callbacks run once per world draw. */
        public void layer(double from, double to, Layer layer) {
            if (ended || !(from >= 0 && to > from && Double.isFinite(to)))
                throw new IllegalArgumentException("layer interval");
            layers.add(new Span(from, to, Objects.requireNonNull(layer)));
        }

        void draw(WorldDraw draw, double time) {
            int count = layers.size();
            for (int i = 0; i < count && !ended; i++) {
                Span span = layers.get(i);
                if (time >= span.from && time < span.to)
                    span.layer.draw(draw, (time - span.from) / (span.to - span.from));
            }
        }

        public void onStop(Runnable release) {
            if (ended) release.run();
            else cleanup.push(Objects.requireNonNull(release));
        }

        public void shader(double seconds, LongSupplier spawn) {
            timeline.at(seconds, () -> {
                long handle = spawn.getAsLong();
                if (handle != 0) onStop(() -> ClientShaders.stop(handle));
            });
        }

        private void finish() {
            ended = true;
            layers.clear();
            timeline.stop();
            RuntimeException failure = null;
            while (!cleanup.isEmpty()) {
                try { cleanup.pop().run(); }
                catch (RuntimeException ex) {
                    if (failure == null) failure = ex;
                    else if (failure != ex) failure.addSuppressed(ex);
                }
            }
            if (failure != null) throw failure;
        }
    }

    private Clip active;
    private Object world;
    private long start, last;
    private double duration;

    public boolean playing() { return active != null; }

    public void play(double seconds, Consumer<Clip> setup) {
        var level = Minecraft.getInstance().level;
        if (level == null) { close(); return; }
        begin(level, level.getGameTime(), seconds, setup);
    }

    void begin(Object level, long now, double seconds, Consumer<Clip> setup) {
        if (!(seconds > 0 && Double.isFinite(seconds))) throw new IllegalArgumentException("duration");
        close();
        world = level;
        start = last = now;
        duration = seconds;
        Clip clip = active = new Clip();
        try {
            setup.accept(clip);
            if (active == clip) advance(level, now);
        } catch (RuntimeException | Error ex) {
            abort(clip, ex);
            throw ex;
        }
    }

    @Override public void tick() {
        if (active == null) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.level != world) close();
        else if (!mc.isPaused()) advance(mc.level, mc.level.getGameTime());
    }

    @Override public void renderWorld(WorldDraw draw) {
        Clip clip = active;
        if (clip == null || clip.layers.isEmpty() || Minecraft.getInstance().level != world) return;
        double elapsed = (last - start + draw.partialTick()) / 20.0;
        if (elapsed >= duration) return;
        try { clip.draw(draw, elapsed); }
        catch (RuntimeException | Error ex) {
            abort(clip, ex);
            throw ex;
        }
    }

    void advance(Object level, long now) {
        Clip clip = active;
        if (clip == null) return;
        if (level != world || now < last) { close(); return; }
        last = now;
        double elapsed = (now - start) / 20.0;
        if (elapsed > duration) { close(); return; }
        try {
            clip.elapsed = elapsed;
            clip.timeline.advance(elapsed);
            if (active == clip && elapsed >= duration) close();
        } catch (RuntimeException | Error ex) {
            abort(clip, ex);
            throw ex;
        }
    }

    private void abort(Clip clip, Throwable cause) {
        if (active != clip) return;
        try { close(); }
        catch (RuntimeException ex) { if (ex != cause) cause.addSuppressed(ex); }
    }

    @Override public void close() {
        Clip clip = active;
        active = null;
        world = null;
        if (clip != null) clip.finish();
    }
}
