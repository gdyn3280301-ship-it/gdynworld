package com.gaodynasty.gdynworld.api.script;

import java.util.*;
import java.util.function.Function;

/** Owner-thread task group. Names are private to this scope. Close cancels all remaining jobs. */
public final class CoScope implements AutoCloseable {
    private final Function<Runnable,Job> start;
    private final Map<String, Job> jobs = new LinkedHashMap<>();
    private final Set<String> starting = new HashSet<>();
    private boolean closed;

    public CoScope(Function<Runnable,Job> start) { this.start = start; }

    public Job once(String key, Runnable body) { return run(key,body,false); }
    public Job replace(String key, Runnable body) { return run(key,body,true); }
    public Job launch(String key, Runnable body) { return once(key,body); }
    public Job running(String key) { return jobs.get(key); }

    private Job run(String key, Runnable body, boolean replace) {
        Objects.requireNonNull(key);
        if (closed || !starting.add(key)) throw new IllegalStateException("Closed scope or reentrant launch: "+key);
        try {
            Job old = jobs.get(key);
            if (old != null && !old.done()) {
                if (!replace) return old;
                old.cancel();
            }
            if (closed) throw new IllegalStateException("Scope closed during cancellation");
            Job job = start.apply(body);
            if (closed) job.cancel();
            else if (!job.done()) {
                jobs.put(key,job);
                job.finished().once(done -> jobs.remove(key,done));
            }
            return job;
        } finally { starting.remove(key); }
    }

    @Override public void close() {
        closed = true;
        for (Job job : List.copyOf(jobs.values())) job.cancel();
        jobs.clear();
    }
}
