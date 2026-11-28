package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;

/**
 * One step of NPC behaviour (a behaviour-tree node). A node runs a little every tick and answers
 * {@link Status#RUNNING} until it has {@link Status#SUCCESS succeeded} or {@link Status#FAILURE failed}.
 * Bigger behaviours are built by combining nodes (see {@link Nodes}), never by nesting ifs.
 * <p>
 * Every node can say what it is doing ({@link #phase()}, a lang key); a combination reports the
 * phase of the child that is running, so the UI shows e.g. "Attack › Approaching".
 */
public interface Node {
    enum Status { RUNNING, SUCCESS, FAILURE }

    /** Called before the first tick (and again whenever the node is restarted). */
    default void start(GdynNpc npc) {}

    Status tick(GdynNpc npc);

    /** Called when the node finishes or is interrupted. */
    default void stop(GdynNpc npc) {}

    /** Lang key of what is happening right now (the deepest running step), or "" for nothing to show. */
    String phase();
}
