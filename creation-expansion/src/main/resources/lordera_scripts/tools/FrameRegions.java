package creation.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** Connected assemblies, independent of chunk borders. Only explicitly enrolled cells enter the index. */
final class FrameRegions {
    private static final Direction[] SIDES=Direction.values();
    private static final int PROJECT_LIMIT=4096, REGION_LIMIT=1024;
    static final class Region {
        final Map<BlockPos,BlockState> cells=new LinkedHashMap<>();
        Set<BlockPos> stable;
        final Set<BlockPos> oversizedJoints=new HashSet<>();
    }
    private final Map<BlockPos,Region> index=new HashMap<>();
    private final ArrayDeque<Region> queue=new ArrayDeque<>();

    boolean empty() { return queue.isEmpty(); }
    Region next() {
        var region=queue.removeFirst();
        queue.addLast(region);
        return region;
    }

    void add(BlockPos pos,BlockState state) {
        Region old=index.get(pos);
        if (old!=null) {
            old.cells.put(pos,state);
            old.stable=null;
            return;
        }
        if (index.size()>=PROJECT_LIMIT) return;
        var adjacent=new LinkedHashSet<Region>();
        int count=1;
        Region largest=null;
        for (var side : SIDES) {
            Region r=index.get(pos.relative(side));
            if (r==null || !adjacent.add(r)) continue;
            count+=r.cells.size();
            if (largest==null || largest.cells.size()<r.cells.size()) largest=r;
        }
        if (count>REGION_LIMIT) {
            // Never simulate two sides of a known oversized joint as independent structures.
            for (var region : adjacent) {
                region.oversizedJoints.add(pos);
                region.stable=null;
            }
            return;
        }
        if (largest==null) { largest=new Region(); queue.addLast(largest); }
        for (Region r : adjacent) if (r!=largest) {
            queue.remove(r);
            largest.oversizedJoints.addAll(r.oversizedJoints);
            largest.cells.putAll(r.cells);
            for (var cell : r.cells.keySet()) index.put(cell,largest);
        }
        largest.cells.put(pos,state);
        index.put(pos,largest);
        largest.stable=null;
    }

    /** Only the affected assembly needs a new connectivity pass after a cut. */
    void remove(Region region,Collection<BlockPos> removed) {
        queue.remove(region);
        for (var cell : region.cells.keySet()) index.remove(cell);
        region.cells.keySet().removeAll(removed);
        var pending=new ArrayDeque<BlockPos>();
        while (!region.cells.isEmpty()) {
            var fragment=new Region();
            queue.addLast(fragment);
            fragment.oversizedJoints.addAll(region.oversizedJoints);
            var root=region.cells.keySet().iterator().next();
            pending.add(root);
            index.put(root,fragment);
            while (!pending.isEmpty()) {
                var pos=pending.remove();
                fragment.cells.put(pos,region.cells.remove(pos));
                for (var side : SIDES) {
                    var other=pos.relative(side);
                    if (region.cells.containsKey(other) && index.putIfAbsent(other,fragment)==null) pending.add(other);
                }
            }
        }
    }
}
