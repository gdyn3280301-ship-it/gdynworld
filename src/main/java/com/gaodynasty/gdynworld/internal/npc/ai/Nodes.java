package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The building blocks for NPC behaviour. Four ways to combine steps are enough for everything:
 * <ul>
 *   <li>{@link #sequence}: do steps one after another (fails as soon as one fails);</li>
 *   <li>{@link #select}: each tick, do the first branch whose condition holds (switching branches
 *       interrupts the old one cleanly) — this replaces if/else chains;</li>
 *   <li>{@link #repeat}: do a step again and again (until it fails);</li>
 *   <li>{@link #until}: keep doing a step until a condition holds, then succeed.</li>
 * </ul>
 * Leaves are small actions: {@link #action}, {@link #run}, {@link #waitTicks}, plus the movement and
 * combat steps elsewhere in this package. Scripts can use all of these too.
 */
public final class Nodes {
    private Nodes() {}

    public static final String PREFIX = "phase.gdynworld.";

    // ---- leaves ----

    /** A step that does {@code tick} every tick until it returns SUCCESS or FAILURE. */
    public static Node action(String phase, Function<GdynNpc, Node.Status> tick) {
        return new Node() {
            @Override
            public Node.Status tick(GdynNpc npc) {
                return tick.apply(npc);
            }

            @Override
            public String phase() {
                return PREFIX + phase;
            }
        };
    }

    /** A step that does something once and succeeds. */
    public static Node run(String phase, Consumer<GdynNpc> once) {
        return action(phase, npc -> {
            once.accept(npc);
            return Node.Status.SUCCESS;
        });
    }

    /** Waits {@code ticks} ticks (e.g. a wind-up or a recovery), doing {@code each} every tick meanwhile. */
    public static Node waitTicks(String phase, int ticks, Consumer<GdynNpc> each) {
        return new Node() {
            private int left;

            @Override
            public void start(GdynNpc npc) {
                left = ticks;
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                each.accept(npc);
                return --left <= 0 ? Node.Status.SUCCESS : Node.Status.RUNNING;
            }

            @Override
            public String phase() {
                return PREFIX + phase;
            }
        };
    }

    // ---- combinations ----

    public static Node sequence(Node... steps) {
        return new Node() {
            private int index;

            @Override
            public void start(GdynNpc npc) {
                index = 0;
                steps[0].start(npc);
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                while (true) {
                    Node.Status s = steps[index].tick(npc);
                    if (s != Node.Status.SUCCESS) {
                        if (s == Node.Status.FAILURE) {
                            steps[index].stop(npc);
                        }
                        return s;
                    }
                    steps[index].stop(npc);
                    if (++index >= steps.length) {
                        return Node.Status.SUCCESS;
                    }
                    steps[index].start(npc);
                    return Node.Status.RUNNING; // next step starts working next tick
                }
            }

            @Override
            public void stop(GdynNpc npc) {
                if (index < steps.length) {
                    steps[index].stop(npc);
                }
            }

            @Override
            public String phase() {
                return steps[Math.min(index, steps.length - 1)].phase();
            }
        };
    }

    /** One branch of {@link #select}: do {@code node} while {@code when} holds (null = always). */
    public record Branch(@Nullable Predicate<GdynNpc> when, Node node) {}

    public static Branch when(Predicate<GdynNpc> condition, Node node) {
        return new Branch(condition, node);
    }

    public static Branch otherwise(Node node) {
        return new Branch(null, node);
    }

    /**
     * Each tick: the first branch whose condition holds runs. If that is a different branch than
     * last tick, the old one is stopped and the new one started. Returns the running branch's status
     * (FAILURE if no branch applies).
     */
    public static Node select(Branch... branches) {
        List<Branch> list = List.of(branches);
        return new Node() {
            @Nullable
            private Branch active;

            @Override
            public Node.Status tick(GdynNpc npc) {
                Branch pick = null;
                for (Branch b : list) {
                    if (b.when() == null || b.when().test(npc)) {
                        pick = b;
                        break;
                    }
                }
                if (pick != active) {
                    if (active != null) {
                        active.node().stop(npc);
                    }
                    active = pick;
                    if (active != null) {
                        active.node().start(npc);
                    }
                }
                if (active == null) {
                    return Node.Status.FAILURE;
                }
                Node.Status s = active.node().tick(npc);
                if (s != Node.Status.RUNNING) {
                    active.node().stop(npc);
                    active = null; // restart it (or another branch) next tick
                }
                return s;
            }

            @Override
            public void stop(GdynNpc npc) {
                if (active != null) {
                    active.node().stop(npc);
                    active = null;
                }
            }

            @Override
            public String phase() {
                return active != null ? active.node().phase() : "";
            }
        };
    }

    /** Runs {@code node} over and over; fails when it fails, never succeeds on its own. */
    public static Node repeat(Node node) {
        return new Node() {
            @Override
            public void start(GdynNpc npc) {
                node.start(npc);
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                Node.Status s = node.tick(npc);
                if (s == Node.Status.SUCCESS) {
                    node.stop(npc);
                    node.start(npc);
                    return Node.Status.RUNNING;
                }
                return s;
            }

            @Override
            public void stop(GdynNpc npc) {
                node.stop(npc);
            }

            @Override
            public String phase() {
                return node.phase();
            }
        };
    }

    /** Keeps doing {@code node} (restarting it when it ends) until {@code done} holds, then succeeds. */
    public static Node until(Predicate<GdynNpc> done, Node node) {
        return new Node() {
            @Override
            public void start(GdynNpc npc) {
                node.start(npc);
            }

            @Override
            public Node.Status tick(GdynNpc npc) {
                if (done.test(npc)) {
                    return Node.Status.SUCCESS;
                }
                Node.Status s = node.tick(npc);
                if (s != Node.Status.RUNNING) {
                    node.stop(npc);
                    node.start(npc);
                }
                return Node.Status.RUNNING;
            }

            @Override
            public void stop(GdynNpc npc) {
                node.stop(npc);
            }

            @Override
            public String phase() {
                return node.phase();
            }
        };
    }
}
