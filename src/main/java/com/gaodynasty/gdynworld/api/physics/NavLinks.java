package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.path.DeckPassage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.function.Predicate;

/** Server thread. A directed connection between two support blocks. A null piece
 * means terrain. Piece coordinates are local cells, not storage or world coordinates.
 * The action gets current world foot positions (blocks) and elapsed server ticks.
 * It owns leg motion only. Return FAILED to yield to automatic routing.
 * Arrival is independently checked against the actual support. Close to unregister;
 * script unloading does this automatically. Register the reverse direction separately. */
public final class NavLinks {
    private NavLinks() {}

    /** Register a driven elevator. Cabin floor is one local support cell. Stops are
     * adjacent world support cells, one per floor, on the same shaft. The script
     * drives the cabin. NPCs wait for it and share its capacity in both directions. */
    public static Handle elevator(ScriptBase owner, ServerLevel level, End cabin, int capacity,
                                  BlockPos... stops) {
        return elevator(owner,level,cabin,capacity,(npc,stop)->{},stops);
    }

    /** The request callback receives the world support cell at pickup and again on boarding
     * for the destination. Schedule the drive in script. Do not move an NPC in this callback. */
    public static Handle elevator(ScriptBase owner, ServerLevel level, End cabin, int capacity,
                                  java.util.function.BiConsumer<GdynNpc,BlockPos> request, BlockPos... stops) {
        return owner.own(com.gaodynasty.gdynworld.internal.npc.ai.path.LiftRoute.register(
                level,cabin,capacity,request,stops));
    }

    /** Submit a fixed destination to the normal script command queue. Cross-dimension
     * travel needs a direct linked portal. The destination NPC is a new entity;
     * the movement order is reissued there, not arbitrary queued script branches. */
    public static boolean travel(GdynNpc npc, ServerLevel destination, net.minecraft.world.phys.Vec3 feet) {
        if (!destination.getServer().isSameThread() || npc.getServer()!=destination.getServer()
                || !npc.isAlive()) return false;
        return com.gaodynasty.gdynworld.internal.npc.NpcCommands.order(null,npc,
                com.gaodynasty.gdynworld.internal.npc.ai.move.MoveTree.travel(destination,feet));
    }

    public record End(BlockPiece piece, BlockPos floor) {
        public End { floor = floor.immutable(); }
    }

    public enum Result { RUNNING, COMPLETE, FAILED }

    @FunctionalInterface
    public interface Action {
        Result tick(GdynNpc npc, net.minecraft.world.phys.Vec3 entry,
                    net.minecraft.world.phys.Vec3 exit, int ticks);
    }

    /** Cost in equivalent walking blocks. Lowest approach + cost + remaining distance
     * wins among eligible scripted links. Automatic connections are the fallback. */
    public static Handle connect(ScriptBase owner, ServerLevel level, End from, End to,
                                 int capacity, double cost, Predicate<GdynNpc> allowed, Action action) {
        return owner.own(DeckPassage.register(level,from,to,capacity,cost,allowed,action));
    }
}
