package com.gaodynasty.gdynworld.api.script;

/** A typed coroutine job. Inspect or control only on its owning game thread. */
public interface Task<T> extends Job {
    enum State { RUNNING, WAITING, PAUSED, SUCCEEDED, CANCELLED, FAILED }
    State status();
    /** Throws CoFailed on failure or cancellation. */
    T result();
    void pause();
    void resume();
}
