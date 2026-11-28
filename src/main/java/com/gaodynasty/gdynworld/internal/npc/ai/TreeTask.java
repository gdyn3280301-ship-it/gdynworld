package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;

/**
 * A task whose behaviour is a tree of {@link Node}s: the task ends when the tree succeeds or fails.
 * Subclasses only build the tree and say what activity it is; the phase shown to players comes
 * from whichever step is running.
 */
public abstract class TreeTask implements NpcTask {
    private final Node root;

    protected TreeTask(Node root) {
        this.root = root;
    }

    @Override
    public void start(GdynNpc npc) {
        root.start(npc);
    }

    @Override
    public boolean tick(GdynNpc npc) {
        return root.tick(npc) != Node.Status.RUNNING;
    }

    @Override
    public void stop(GdynNpc npc) {
        root.stop(npc);
    }

    @Override
    public String phase() {
        return root.phase();
    }
}
