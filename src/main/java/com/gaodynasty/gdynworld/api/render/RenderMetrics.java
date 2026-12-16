package com.gaodynasty.gdynworld.api.render;

import java.util.Map;
import com.gaodynasty.gdynworld.internal.client.fx.RenderProfile;

/** Read on the client thread. Memory includes idle images. GPU samples require the profiler. */
public record RenderMetrics(int pressure, int targetFps, long targetBytes, long idleBytes,
                            boolean gpuTiming, Map<String,Timing> passes) {
    public record Timing(double averageMs, double peakMs, int samples) {}
    public RenderMetrics { passes = Map.copyOf(passes); }
    /** Allocation-free read for per-frame policy decisions. */
    public static int pressureLevel() { return RenderProfile.pressure(); }
    public static RenderMetrics current() { return RenderProfile.metrics(); }
}
