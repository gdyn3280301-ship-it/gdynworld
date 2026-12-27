package runtime;

import com.gaodynasty.gdynworld.api.script.*;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;

public class CoroutineTest extends ScriptTest {
    private final Signal<String> first = new Signal<>("test:first");
    private final Signal<String> second = new Signal<>("test:second");
    private int exits;

    @Coroutine private int answer() {
        Co.sleep(2);
        return 42;
    }

    @Coroutine private void publish() {
        Co.sleep(2);
        second.emit("ready");
        first.emit("late");
    }

    @Coroutine private void child() {
        try { Co.await(first); }
        finally { exits++; }
    }

    @Coroutine private void parent() {
        Co.launchChild(this::child);
        Co.sleep(80);
    }

    @Test(timeout = 60) @Coroutine
    public void waits(TestSite t) {
        long start = t.level().getGameTime();
        boolean ready = Co.waitUntil(() -> false, 10);
        t.expect("timeout returns false", !ready);
        t.expect("no early timeout", t.level().getGameTime() - start >= 10);
        Co.launchChild(this::publish);
        Co.First result = Co.awaitAny(10, first, second);
        t.expect("first emission wins", result.is(second) && "ready".equals(result.get(second)));
        t.expect("both listeners detached", !first.listened() && !second.listened());
        Co.First none = Co.awaitAny(2, first, second);
        t.expect("timeout detaches", none.timedOut() && !first.listened() && !second.listened());
    }

    @Test(timeout = 60) @Coroutine
    public void values(TestSite t) {
        int value = answer();
        t.expect("nested primitive", value == 42);
        Task<Integer> task = Co.async(this::answer);
        task.pause();
        Co.sleep(4);
        t.expect("pause holds timer", task.status() == Task.State.PAUSED);
        task.resume();
        int actual = Co.await(task);
        t.expect("typed result", actual == 42 && task.done());
        boolean completed = Co.withTimeout(3, this::child);
        t.expect("timeout unwinds child", !completed && exits == 1 && !first.listened());
    }

    @Test(timeout = 60) @Coroutine
    public void lifecycle(TestSite t) {
        try (CoScope group = Coroutines.scope(this, t.level())) {
            Job job = group.once("root", this::parent);
            t.expect("once reuses handle", job == group.once("root", this::parent));
            String source = ScriptPacks.source(getClass()).orElseThrow();
            t.expect("diagnostics expose child and stack", Coroutines.active().stream().anyMatch(info ->
                    source.equals(info.source()) && info.children() == 1 && !info.stack().isEmpty()));
            job.cancel();
            t.expect("synchronous child finally", exits == 1 && !first.listened() && group.running("root") == null);
            group.once("root", this::parent);
            group.replace("root", this::parent);
            t.expect("replace cancels once", exits == 2 && first.listened());
        }
        t.expect("close releases child", exits == 3 && !first.listened());
        Co.nextTick();
        t.expect("no duplicate cleanup", exits == 3);
    }

    @Test(timeout = 60) @Coroutine
    public void profile(TestSite t) {
        String source = ScriptPacks.source(getClass()).orElseThrow();
        ScriptProfile.start(5);
        try (Subscription sub = first.on(value -> {})) {
            first.emit("one");
            first.emit("two");
            t.expect("counts by source", ScriptProfile.snapshot().stream().anyMatch(row ->
                    source.equals(row.source()) && "test:first".equals(row.callback()) && row.calls() == 2));
        } finally {
            ScriptProfile.stop();
        }
        Co.nextTick();
        t.expect("stop clears snapshot", ScriptProfile.snapshot().isEmpty());
    }
}
