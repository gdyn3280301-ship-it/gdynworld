package npc;

import com.gaodynasty.gdynworld.api.script.Command;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.exec.Behaviors;
import com.gaodynasty.gdynworld.internal.exec.Branch;
import com.gaodynasty.gdynworld.internal.exec.Executor;
import com.gaodynasty.gdynworld.internal.exec.SharedResources;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

/** 等手脚、等共享资源：谁先谁后、多久让一次、取消、出错，都和逐刻重算的老做法一样；等着的时候不花多少时间。 */
public class WaitTest extends ScriptTest {
    static final long HANDS = 1, LEGS = 2, HEAD = 4, WHOLE = 7;

    /** 一个不是实体的执行者。 */
    static final class Doer implements Executor.Host<Doer> {
        final SharedResources pool;
        final Executor<Doer> exec = new Executor<>(this);
        boolean obeying;
        long released;
        int changes;

        Doer(SharedResources pool) { this.pool = pool; }

        @Override public Doer actor() { return this; }
        @Override public long whole() { return WHOLE; }
        @Override public boolean obeying() { return obeying; }
        @Override public SharedResources shared() { return pool; }
        @Override public void released(long mask) { released = released * 31 + mask; }
        @Override public void changed() { changes++; }
    }

    /** 分几个阶段、每阶段占不同部位的活。 */
    static final class Job implements Behavior<Doer> {
        final int id;
        final long[] masks;
        final int[] ticks;
        final boolean fails, endless;
        final Consumer<String> log;
        int stage, done;

        Job(int id, long[] masks, int[] ticks, boolean fails, boolean endless, Consumer<String> log) {
            this.id = id; this.masks = masks; this.ticks = ticks; this.fails = fails; this.endless = endless; this.log = log;
        }

        @Override public void start(Doer a) { stage = done = 0; log.accept("s" + id); }
        @Override public void stop(Doer a) { log.accept("x" + id); }
        @Override public void resumed(Doer a) { log.accept("r" + id); }
        @Override public Status tick(Doer a) {
            log.accept("t" + id);
            if (++done >= ticks[stage]) {
                done = 0;
                if (stage + 1 < masks.length) stage++;
                else return fails ? Status.FAILURE : Status.SUCCESS;
            }
            return Status.RUNNING;
        }
        @Override public long body() { return masks[stage]; }
        @Override public long fullBody() { long m = 0; for (int i = stage; i < masks.length; i++) m |= masks[i]; return m; }
        @Override public boolean endless() { return endless; }
    }

    private static Command command(Random r) {
        var how = Command.Enqueue.values()[r.nextInt(3)];
        return switch (r.nextInt(4)) {
            case 0 -> Command.player(new java.util.UUID(1, 2), how, Set.of(), 0);
            case 1 -> Command.script(how);
            case 2 -> Command.autonomy();
            default -> Command.scheduler("test");
        };
    }

    /** 随机下令、撤令、换优先级、听令，把每刻谁在做、谁在等、占着什么全部记下来算成一个数。 */
    static long history(long seed, int length) {
        Random r = new Random(seed);
        long[] hash = {17};
        Consumer<String> log = s -> hash[0] = hash[0] * 1_000_003 + s.hashCode();
        Doer d = new Doer(new SharedResources());
        int[] next = {0};
        int[] priorities = {1, 5, 5, 10, 15, 15, 20};
        for (int t = 0; t < length; t++) {
            if (r.nextInt(12) == 0) {
                int stages = 1 + r.nextInt(3);
                long[] masks = new long[stages];
                int[] ticks = new int[stages];
                for (int i = 0; i < stages; i++) {
                    masks[i] = r.nextInt(6) == 0 ? Behavior.INHERIT & WHOLE : r.nextInt(8);
                    ticks[i] = r.nextInt(5) == 0 ? 150 + r.nextInt(400) : 1 + r.nextInt(25);
                }
                var job = new Job(next[0]++, masks, ticks, r.nextInt(5) == 0, r.nextInt(8) == 0, log);
                var b = Branch.<Doer>of(job).priority(priorities[r.nextInt(priorities.length)]).origin(command(r));
                if (r.nextInt(3) == 0) b.resident().key(r.nextBoolean() ? "k" + r.nextInt(4) : "");
                b.onReceipt(x -> log.accept("b" + job.id + x.state() + x.reason()));
                log.accept("+" + d.exec.submit(b));
            }
            List<Branch<Doer>> all = new ArrayList<>(d.exec.commands());
            all.addAll(d.exec.residents());
            if (!all.isEmpty()) {
                var any = all.get(r.nextInt(all.size()));
                if (r.nextInt(60) == 0) d.exec.remove(any, Command.script(Command.Enqueue.REPLACE));
                if (r.nextInt(80) == 0) d.exec.reorder(any, r.nextInt(3), Command.script(Command.Enqueue.REPLACE));
                if (r.nextInt(60) == 0) any.setPriority(priorities[r.nextInt(priorities.length)]);
            }
            if (r.nextInt(400) == 0) d.exec.stop(Command.script(Command.Enqueue.REPLACE));
            if (r.nextInt(500) == 0) d.exec.unstash(d.exec.stash());
            if (r.nextInt(150) == 0) {
                d.obeying = !d.obeying;
                d.exec.obeyChanged(d.obeying);
            }
            if (r.nextInt(200) == 0) d.obeying = !d.obeying;   // 没走 obeyChanged 的
            d.exec.tick();
            for (var list : List.of(d.exec.commands(), d.exec.residents())) {
                for (var b : list) log.accept(((Job) b.node()).id + "" + b.state() + b.phase() + b.claim() + b.held() + b.suspended() + b.started());
            }
            log.accept("r" + d.released + "c" + d.changes);
        }
        d.exec.clear();
        return hash[0];
    }

    /** 逐刻重算的老执行器跑出来的数（2026-12-24 改成按变化唤醒之前记下的）。 */
    private static final long OLD = -99344287375422955L;

    @Test
    public void sameAsPolling(TestSite t) {
        long all = 7;
        for (int seed = 0; seed < 60; seed++) all = all * 1_000_003 + history(seed, 3000);
        t.note("history", Long.toString(all));
        t.expect("same decisions as before", all == OLD);
    }

    // ---- 共享资源 ----

    /** 拿着共享资源做 {@code ticks} 刻。 */
    private static Branch<Doer> hold(Set<String> ids, int ticks, List<String> order, String name) {
        return Branch.<Doer>of(Behaviors.reserve(x -> ids, new Behavior<>() {
            int left;
            @Override public void start(Doer a) { left = ticks; order.add(name); }
            @Override public Status tick(Doer a) { return --left <= 0 ? Status.SUCCESS : Status.RUNNING; }
            @Override public long body() { return HANDS; }
        })).origin(Command.script(Command.Enqueue.APPEND));
    }

    private static void run(int ticks, Doer... who) {
        for (int i = 0; i < ticks; i++) for (Doer d : who) d.exec.tick();
    }

    @Test
    public void twoSeatsFreedAtOnce(TestSite t) {
        var pool = new SharedResources();
        pool.define("seat", 2);
        List<String> order = new ArrayList<>();
        Doer a = new Doer(pool), b = new Doer(pool), first = new Doer(pool), second = new Doer(pool);
        a.exec.submit(hold(Set.of("seat"), 10_000, order, "a"));
        b.exec.submit(hold(Set.of("seat"), 10_000, order, "b"));
        first.exec.submit(hold(Set.of("seat"), 10_000, order, "first"));
        second.exec.submit(hold(Set.of("seat"), 10_000, order, "second"));
        run(5, a, b, first, second);
        t.expect("both waiting", order.size()).is(2);
        a.exec.clear();
        b.exec.clear();
        run(5, second, first);   // 后来的先轮到推进
        t.expect("both seats taken: " + order, order.size()).is(4);
        t.expect("in turn", order.get(2).equals("first"));
    }

    @Test
    public void turnsAndCancelling(TestSite t) {
        var pool = new SharedResources();
        List<String> order = new ArrayList<>();
        Doer h = new Doer(pool), both = new Doer(pool), left = new Doer(pool), right = new Doer(pool);
        h.exec.submit(hold(Set.of("l"), 10_000, order, "h"));
        run(3, h);
        both.exec.submit(hold(Set.of("l", "r"), 5, order, "both"));   // 等 l，r 空着也排在前面
        run(1, both);
        right.exec.submit(hold(Set.of("r"), 5, order, "right"));
        left.exec.submit(hold(Set.of("l"), 5, order, "left"));
        run(5, h, both, right, left);
        t.expect("later ones queue behind it", order.size()).is(1);
        both.exec.clear();   // 不等了：r 本来就空着，马上轮到 right
        run(5, h, right, left);
        t.expect("the free one moves on: " + order, order.contains("right"));
        t.expect("the busy one still waits", !order.contains("left"));
        h.exec.clear();
        run(5, right, left);
        t.expect("released", order.contains("left"));
        run(20, right, left);
        t.expect("nothing left behind", pool.free("l") == 1 && pool.free("r") == 1);
        both.exec.submit(hold(Set.of("l", "r"), 5, order, "again"));
        run(20, both);
        t.expect("and usable again", order.contains("again"));
    }

    @Test
    public void crossedNeverHangs(TestSite t) {
        var pool = new SharedResources();
        List<String> order = new ArrayList<>();
        Doer a = new Doer(pool), b = new Doer(pool);
        for (Object[] x : new Object[][] {{a, "1", "2"}, {b, "2", "1"}}) {
            Behavior<Doer> inner = Behaviors.reserve(d -> Set.of((String) x[2]), Behaviors.waitTicks("", 5, d -> {}));
            ((Doer) x[0]).exec.submit(Branch.<Doer>of(Behaviors.reserve(d -> Set.of((String) x[1]),
                    Behaviors.sequence(Behaviors.waitTicks("", 3, d -> {}), inner))).origin(Command.script(Command.Enqueue.APPEND)));
        }
        run(60, a, b);
        t.expect("both ended", a.exec.idle() && b.exec.idle());
        t.expect("all free", pool.free("1") == 1 && pool.free("2") == 1);
    }

    @Test(allowErrors = true)
    public void errorsLetGo(TestSite t) {
        var pool = new SharedResources();
        List<String> order = new ArrayList<>();
        Doer bad = new Doer(pool), next = new Doer(pool);
        bad.exec.submit(Branch.<Doer>of(Behaviors.reserve(d -> Set.of("x"), new Behavior<Doer>() {
            @Override public void start(Doer a) { throw new IllegalStateException("on purpose"); }
            @Override public Status tick(Doer a) { return Status.RUNNING; }
            @Override public long body() { return HANDS; }
        })).origin(Command.script(Command.Enqueue.APPEND)));
        bad.exec.submit(Branch.<Doer>of(new Job(1, new long[] {HANDS}, new int[] {1000}, false, false, order::add)).origin(Command.script(Command.Enqueue.APPEND)));
        run(1, bad);
        next.exec.submit(hold(Set.of("x"), 5, order, "next"));
        run(6, bad, next);
        t.expect("the place was given back", order.contains("next"));
        t.expect("the hands too", order.contains("s1"));
    }

    // ---- 耗时 ----

    /** 一棵和真的差不多深的树：顺序里套守卫和条件分支。 */
    private static Behavior<Doer> tree(long mask, int ticks) {
        Behavior<Doer> leaf = Behaviors.uses(mask, Behaviors.waitTicks("", ticks, d -> {}));
        return Behaviors.sequence(Behaviors.guard(d -> true, Behaviors.select(new Behaviors.Option<>(d -> true, leaf))),
                Behaviors.uses(mask, Behaviors.waitTicks("", ticks, d -> {})), Behaviors.uses(mask, Behaviors.waitTicks("", ticks, d -> {})));
    }

    /** 1000 个执行者，各有一件在做的、{@code waiting} 件等着的（一半排队、一半抢不到手）。 */
    private static double cost(int waiting, int rounds) {
        List<Doer> all = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            Doer d = new Doer(new SharedResources());
            d.exec.submit(Branch.of(tree(WHOLE, 1_000_000)).priority(15).origin(Command.script(Command.Enqueue.APPEND)));
            for (int k = 0; k < waiting; k++) {
                var b = Branch.of(tree(k % 4 == 0 ? HANDS : LEGS, 1_000_000)).priority(5);
                d.exec.submit(k % 2 == 0 ? b.priority(15).origin(Command.script(Command.Enqueue.APPEND)) : b.resident().origin(Command.autonomy()));
            }
            all.add(d);
        }
        for (int i = 0; i < rounds; i++) for (Doer d : all) d.exec.tick();
        long t0 = System.nanoTime();
        for (int i = 0; i < rounds; i++) for (Doer d : all) d.exec.tick();
        return (System.nanoTime() - t0) / 1e6 / rounds;
    }

    @Test
    public void bench(TestSite t) {
        for (int w : new int[] {0, 2, 8}) {
            cost(w, 200);
            t.note("1000 doers, " + w + " waiting each: ms per tick", cost(w, 600));
        }
        for (int n : new int[] {200, 1000}) {
            var pool = new SharedResources();
            List<String> order = new ArrayList<>();
            List<Doer> all = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Doer d = new Doer(pool);
                d.exec.submit(hold(Set.of("bench"), 1, order, String.valueOf(i)));
                all.add(d);
            }
            long t0 = System.nanoTime();
            int ticks = 0;
            while (order.size() < n && ticks < n * 6) {
                for (Doer d : all) d.exec.tick();
                ticks++;
            }
            t.note(n + " queue for one place: ms per tick", (System.nanoTime() - t0) / 1e6 / ticks);
            t.expect(n + " all served", order.size()).is(n);
            boolean sorted = true;
            for (int i = 0; i < n; i++) sorted &= order.get(i).equals(String.valueOf(i));
            t.expect(n + " in turn", sorted);
        }
    }
}
