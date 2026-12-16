package visuals;

import com.gaodynasty.gdynworld.api.script.Shaders;
import java.util.ArrayDeque;
import java.util.function.Consumer;

/** A client-thread owner for one independent group of persistent passes. */
public final class PassGroup implements AutoCloseable {
    private final ArrayDeque<SurfacePass> passes = new ArrayDeque<>();

    public void open(int order, String shader, Shaders.Look look) {
        passes.push(SurfacePass.open(order, shader, look));
    }

    /** Dispose the old group first. Never keep a partial set after a failed setup. */
    public void replace(Consumer<PassGroup> setup) {
        close();
        try { setup.accept(this); }
        catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    public boolean active() { return !passes.isEmpty(); }

    @Override public void close() {
        while (!passes.isEmpty()) passes.pop().close();
    }
}
