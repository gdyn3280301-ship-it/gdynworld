package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.AttackTask;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * What an NPC does on its own, as a list of rules ("reflexes") instead of code spread around the
 * NPC. A rule looks at one event and may answer with a task. Rules are only asked when their event
 * happens and the NPC is free to react (idle, or busy with something it chose itself — never while
 * it carries out an order). Highest priority first; the first answer wins.
 * <p>
 * Built in: fight back when hit (80), go for enemies in sight when idle (50). Stances later just
 * switch rules on and off; scripts can add their own with {@link #register}.
 */
public final class Reflexes {
    public enum Event { HURT, IDLE_SECOND }

    /** One rule. {@code other} is the attacker for HURT, null otherwise. */
    @FunctionalInterface
    public interface Reflex {
        @Nullable
        NpcTask react(GdynNpc npc, Event event, @Nullable LivingEntity other);
    }

    private record Entry(int priority, Reflex reflex) {}

    private static final List<Entry> RULES = new ArrayList<>();

    static {
        register(80, (npc, event, other) -> event == Event.HURT && other != null && other != npc && other.isAlive()
                && !(other instanceof Player) && !(other instanceof GdynNpc) ? new AttackTask(other, true) : null);
        register(50, (npc, event, other) -> {
            if (event != Event.IDLE_SECOND) {
                return null;
            }
            LivingEntity enemy = Fight.nearestEnemy(npc, Fight.NOTICE_RANGE);
            return enemy != null ? new AttackTask(enemy, true) : null;
        });
    }

    private Reflexes() {}

    public static void register(int priority, Reflex reflex) {
        RULES.add(new Entry(priority, reflex));
        RULES.sort(Comparator.comparingInt(Entry::priority).reversed());
    }

    /** Asks the rules; starts the first task one of them gives (as an automatic task). */
    public static void fire(GdynNpc npc, Event event, @Nullable LivingEntity other) {
        if (!npc.freeToReact()) {
            return;
        }
        for (Entry e : RULES) {
            NpcTask task = e.reflex().react(npc, event, other);
            if (task != null) {
                npc.setTask(task);
                return;
            }
        }
    }
}
