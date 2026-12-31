package com.gaodynasty.gdynworld.api.script;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Named block ports in north-facing unit coordinates. Register on both sides during common setup.
 * A script may instead own the returned subscription. Call only on the owning game thread. */
public final class BlockPorts {
    private BlockPorts() {}
    public record Port(String name, Vec3 anchor, AABB bounds) {
        public Port {
            if (name.isBlank() || !Double.isFinite(anchor.lengthSqr()) || bounds==null)
                throw new IllegalArgumentException("Invalid port");
        }
        private Port turn() {
            return new Port(name,new Vec3(1-anchor.z,anchor.y,anchor.x),
                    new AABB(1-bounds.maxZ,bounds.minY,bounds.minX,1-bounds.minZ,bounds.maxY,bounds.maxX));
        }
    }
    private static final Map<Block,Map<Direction,Map<String,Port>>> layouts=new java.util.concurrent.ConcurrentHashMap<>();

    public static Subscription register(Block block,Port... ports) {
        var facing=new EnumMap<Direction,Map<String,Port>>(Direction.class);
        Map<String,Port> current=new LinkedHashMap<>();
        for (Port p:ports) if (current.putIfAbsent(p.name,p)!=null) throw new IllegalArgumentException(p.name);
        for (Direction d:List.of(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST)) {
            facing.put(d,Collections.unmodifiableMap(current));
            var next=new LinkedHashMap<String,Port>();
            for (Port p:current.values()) next.put(p.name,p.turn());
            current=next;
        }
        if (layouts.putIfAbsent(block,facing)!=null) throw new IllegalStateException("Duplicate block layout");
        return ()->layouts.remove(block,facing);
    }

    public static Map<String,Port> of(BlockState state) {
        var layout=layouts.get(state.getBlock());
        if (layout==null) return Map.of();
        var f=state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)?state.getValue(BlockStateProperties.HORIZONTAL_FACING):
                state.hasProperty(BlockStateProperties.FACING)?state.getValue(BlockStateProperties.FACING):Direction.NORTH;
        return layout.get(f.getAxis().isHorizontal()?f:Direction.NORTH);
    }

    public static String nearest(BlockState state,BlockPos pos,Vec3 hit,String a,String b) {
        var ports=of(state);
        var first=ports.get(a);
        var second=ports.get(b);
        if (first==null || second==null) return "";
        var local=hit.subtract(pos.getX(),pos.getY(),pos.getZ());
        return first.anchor.distanceToSqr(local)<=second.anchor.distanceToSqr(local)?a:b;
    }
}
