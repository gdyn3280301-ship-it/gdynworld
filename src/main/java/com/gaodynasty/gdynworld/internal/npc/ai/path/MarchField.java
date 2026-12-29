package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.physics.movement.Movement;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;

/** One reverse, multi-source distance field for a burst of ground orders.
 * Only simple level ground is representable. Null always means run the normal search. */
final class MarchField {
    private static final int TILE = 16, MARGIN = 64, WIDTH = TILE + 2 * MARGIN;
    private static final int LIMIT = 16, THRESHOLD = 6, WINDOW = 5;
    private static final int[] DX = {1,0,-1,0,1,1,-1,-1};
    private static final int[] DZ = {0,1,0,-1,1,-1,1,-1};
    private static final Map<ServerLevel, Batch> BATCHES = PerLevel.map();
    private static final class Batch {
        long tick;
        int built;
        final Long2ObjectOpenHashMap<Slot> tiles = new Long2ObjectOpenHashMap<>();
    }
    static void endTick(ServerLevel level) {
        Batch batch = BATCHES.get(level);
        if (batch == null || batch.tiles.isEmpty()) return;
        long now = level.getGameTime();
        var it = batch.tiles.values().iterator();
        while (it.hasNext()) {
            long age = now - it.next().created;
            if (age < 0 || age >= WINDOW) it.remove();
        }
    }

    private static final class Slot {
        final long created;
        Slot(long created) { this.created = created; }
        int count;
        MarchField field;
    }

    // Main thread only. Never retain an NPC or publish a partially built grid.
    static MarchField request(ServerLevel level, GdynNpc npc, BlockPos start, BlockPos goal, float range, boolean combat) {
        if (!GdynServerConfig.marchFields() || !(npc.moveMode() instanceof com.gaodynasty.gdynworld.internal.npc.ai.move.GroundMode)
                || npc.pathPolicy() != PathPolicy.NONE
                || start.getY() != goal.getY() || !npc.onGround() || npc.getY() != start.getY()
                || npc.getBbWidth() > .95f || npc.getBbHeight() > 2 || npc.isPassenger()
                || npc.getPathfindingMalus(PathType.WALKABLE) != 0 || Movement.held(npc)
                || npc.getClass() != GdynNpc.class || npc.isInWater() || npc.isInLava()
                || !start.closerThan(goal, range) || start.closerThan(goal, 8)) return null;
        Batch batch = BATCHES.computeIfAbsent(level, l -> new Batch());
        if (batch.tick != level.getGameTime()) {
            batch.tick = level.getGameTime();
            batch.built = 0;
        }
        int x = goal.getX() & -TILE, z = goal.getZ() & -TILE;
        long key = BlockPos.asLong(x, goal.getY(), z);
        Slot slot = batch.tiles.get(key);
        if (slot == null || batch.tick - slot.created >= WINDOW || batch.tick < slot.created) {
            if (slot == null && batch.tiles.size() >= 256) return null;
            slot = new Slot(batch.tick);
            batch.tiles.put(key, slot);
        }
        if (slot.field != null) {
            if (slot.field.current(level)) return slot.field;
            slot.field = null;
        }
        if (++slot.count < (combat ? 3 : THRESHOLD) || batch.built >= LIMIT) return null;
        batch.built++;
        return slot.field = new MarchField(level, x - MARGIN, goal.getY(), z - MARGIN);
    }

    private final int x0, y, z0;
    private final SnapshotRegion snapshot;
    private volatile short[] distance;
    private long revision;
    private boolean stale;

    private MarchField(ServerLevel level, int x, int y, int z) {
        x0 = x;
        z0 = z;
        this.y = y;
        snapshot = new SnapshotRegion(level, new BoundingBox(x, y-1, z, x+WIDTH-1, y+1, z+WIDTH-1));
        revision = SectionSnapshots.revision();
    }

    // On delivery, compare the actual immutable section identities only after edits.
    boolean current(ServerLevel level) {
        if (!stale && revision != SectionSnapshots.revision()) {
            revision = SectionSnapshots.revision();
            stale = !snapshot.current(level);
        }
        return !stale;
    }

    private static boolean plain(Block b) {
        return b == Blocks.STONE || b == Blocks.DIRT || b == Blocks.GRASS_BLOCK || b == Blocks.COBBLESTONE
                || b == Blocks.STONE_BRICKS || b == Blocks.SMOOTH_STONE || b == Blocks.OAK_PLANKS;
    }

    private synchronized short[] build() {
        if (distance != null) return distance;
        short[] d = new short[WIDTH * WIDTH];
        Arrays.fill(d, (short)-2);
        var at = new BlockPos.MutableBlockPos();
        // Unknowns, hazards and unsupported terrain also exclude their neighbours.
        // Ordinary full walls can border a path, but never be traversed.
        byte[] cells = new byte[d.length];
        for (int i = 0; i < cells.length; i++) {
            int x = x0 + i % WIDTH, z = z0 + i / WIDTH;
            if (!plain(snapshot.getBlockState(at.set(x, y-1, z)).getBlock())) continue;
            Block foot = snapshot.getBlockState(at.set(x, y, z)).getBlock();
            Block head = snapshot.getBlockState(at.set(x, y+1, z)).getBlock();
            if (!snapshot.loaded(at) || !snapshot.loaded(at.set(x, y, z))) continue;
            if (foot == Blocks.AIR && head == Blocks.AIR) cells[i] = 1;
            else if (plain(foot) && plain(head)) cells[i] = 2;
        }
        int seeds = 0;
        for (int z = 1; z < WIDTH-1; z++) {
            cell: for (int x = 1; x < WIDTH-1; x++) {
                int i = z * WIDTH + x;
                if (cells[i] != 1) continue;
                for (int k=0; k<8; k++) if (cells[i + DX[k] + DZ[k]*WIDTH] == 0) continue cell;
                if (x >= MARGIN && x < MARGIN+TILE && z >= MARGIN && z < MARGIN+TILE) {
                    d[i] = 0;
                    seeds++;
                } else d[i] = -1;
            }
        }
        if (seeds > 0) {
            short[] accelerated = GdynServerConfig.marchGpu() && WIDTH == 144 && MARGIN == 64 && TILE == 16
                    ? MarchGpu.tryBuild(d) : null;
            if (accelerated != null) d = accelerated;
            else expand(d);
        }
        PathStats.fieldBuilt();
        return distance = d;
    }

    static void expand(short[] d) {
        int[] queue = new int[d.length];
        int tail = 0;
        for (int z = MARGIN; z < MARGIN + TILE; z++) {
            for (int i = z * WIDTH + MARGIN; i < z * WIDTH + MARGIN + TILE; i++)
                if (d[i] == 0) queue[tail++] = i;
        }
        for (int head = 0; head < tail; head++) {
            int i = queue[head];
            for (int k = 0; k < 8; k++) {
                int j = i + DX[k] + DZ[k]*WIDTH;
                if (d[j] != -1 || !corner(d,i,k)) continue;
                d[j] = (short)(d[i] + 1);
                queue[tail++] = j;
            }
        }
    }

    private static boolean corner(short[] d, int i, int k) {
        return k < 4 || (d[i + DX[k]] != -2 && d[i + DZ[k]*WIDTH] != -2);
    }

    Path route(BlockPos from, BlockPos goal, float range, int accuracy) {
        int x = from.getX() - x0, z = from.getZ() - z0;
        if (x < 1 || x >= WIDTH-1 || z < 1 || z >= WIDTH-1) return null;
        short[] d = distance;
        if (d == null) d = build();
        int gx = goal.getX()-x0, gz = goal.getZ()-z0;
        int i = x + z*WIDTH;
        if (d[i] < 0 || d[gx + gz*WIDTH] != 0) return null;
        var nodes = new ArrayList<Node>(d[i] + TILE + 1);
        double length = 0;
        while (length < range) {
            Node node = new Node(x+x0, y, z+z0);
            node.type = PathType.WALKABLE;
            nodes.add(node);
            if (Math.abs(x-gx) + Math.abs(z-gz) <= accuracy) return new Path(nodes, goal, true);
            int best = -1, bestSq = Integer.MAX_VALUE;
            // Inside the destination tile require strictly decreasing goal distance.
            // A blocked final approach falls back rather than sharing the wrong endpoint.
            if (d[i] == 0) bestSq = (gx-x)*(gx-x) + (gz-z)*(gz-z);
            for (int k = 0; k < 8; k++) {
                int j = i + DX[k] + DZ[k]*WIDTH;
                if (d[j] != Math.max(0,d[i]-1) || !corner(d,i,k)) continue;
                int a = gx-x-DX[k], b = gz-z-DZ[k], sq = a*a+b*b;
                if (sq < bestSq) { best = k; bestSq = sq; }
            }
            if (best < 0) return null;
            x += DX[best];
            z += DZ[best];
            i = x + z*WIDTH;
            length += best < 4 ? 1 : Math.sqrt(2);
        }
        return null;
    }
}
