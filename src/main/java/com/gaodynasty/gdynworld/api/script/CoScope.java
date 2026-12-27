package com.gaodynasty.gdynworld.api.script;

import java.util.*;
import java.util.function.Function;

/** Owner-thread task group. Names are private to this scope. Close cancels all remaining jobs. */
public final class CoScope implements AutoCloseable {
    private final Function<Runnable,Job> start;
    private final Function<java.util.function.Supplier<?>,Task<?>> typed;
    private final Set<Task<?>> suspended=Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean paused;
    private final Map<String, Job> jobs = new LinkedHashMap<>();
    private final Set<String> starting = new HashSet<>();
    private boolean closed;

    public CoScope(Function<Runnable,Job> start, Function<java.util.function.Supplier<?>,Task<?>> typed) {
        this.start=Objects.requireNonNull(start);
        this.typed=Objects.requireNonNull(typed);
    }

    /** Always replaces the old task, so a name can never cast a previous result of another type. */
    @SuppressWarnings("unchecked")
    public <T> Task<T> async(String key,java.util.function.Supplier<T> body) {
        Objects.requireNonNull(body);
        return (Task<T>)run(key,()->typed.apply(body),true);
    }

    public Map<String,Job> active() { return Map.copyOf(jobs); }
    public boolean cancel(String key) {
        Job job=jobs.get(key);
        if(job==null || job.done()) return false;
        job.cancel();
        return true;
    }

    /** Pauses existing tasks. New launches are rejected until resume. */
    public void pause() {
        if(closed || paused) return;
        paused=true;
        try {
            for(Job job:List.copyOf(jobs.values())) {
                if(job.done() || !(job instanceof Task<?> t) || t.status()==Task.State.PAUSED) continue;
                t.pause();
                suspended.add(t);
            }
        } catch(RuntimeException error) { resume(); throw error; }
    }

    public void resume() {
        if(!paused || closed) return;
        paused=false;
        var snapshot=List.copyOf(suspended);
        suspended.clear();
        for(Task<?> task:snapshot) if(!task.done()) task.resume();
    }

    public Job once(String key, Runnable body) { return run(key,()->start.apply(body),false); }
    public Job replace(String key, Runnable body) { return run(key,()->start.apply(body),true); }
    public Job launch(String key, Runnable body) { return once(key,body); }
    public Job running(String key) { return jobs.get(key); }

    private Job run(String key, java.util.function.Supplier<Job> launch, boolean replace) {
        Objects.requireNonNull(key);
        if (paused) throw new IllegalStateException("Scope is paused");
        if (closed || !starting.add(key)) throw new IllegalStateException("Closed scope or reentrant launch: "+key);
        try {
            Job old = jobs.get(key);
            if (old != null && !old.done()) {
                if (!replace) return old;
                old.cancel();
            }
            if (closed) throw new IllegalStateException("Scope closed during cancellation");
            Job job = launch.get();
            if (closed) job.cancel();
            else if (!job.done()) {
                jobs.put(key,job);
                job.finished().once(done -> { jobs.remove(key,done); suspended.remove(done); });
            }
            return job;
        } finally { starting.remove(key); }
    }

    @Override public void close() {
        closed = true;
        for (Job job : List.copyOf(jobs.values())) job.cancel();
        jobs.clear();
        suspended.clear();
    }
}
