package core;

import com.gaodynasty.gdynworld.api.physics.*;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

import java.util.*;

/** Only detached natural crowns. Never flood-fill a forest through leaves. */
@Script(defaultOn = true)
public class FallingTrees extends RuleScript {
    private static final String TAG = "core:fallen_tree";
    private static final Direction[] DIRECTIONS = Direction.values();
    static final Param<Integer> LIMIT = Param.integer("maxFallingTrees", 4).range(1, 8).step(1).label("param.gdynworld.trees.limit");
    static final Param<Integer> REST = Param.integer("rest_seconds", 6).range(0, 60).step(1).label("param.gdynworld.trees.rest");
    private record Cut(ServerLevel level, BlockPos pos, BlockState trunk, Vec3 direction, boolean player) {}
    private record Strike(ServerLevel level, Vec3 point, Vec3 direction) {}
    private final List<Cut> pending = new ArrayList<>();
    private final List<Strike> strikes = new ArrayList<>();
    private final Map<RigidBody, Integer> resting = new IdentityHashMap<>();
    private boolean restored;

    @Override public void onAttach(MinecraftServer server) {
        NeoForge.EVENT_BUS.register(this);
        own(Damages.WORN.on(w -> {
            if (w.after() >= 1 && w.state().is(BlockTags.LOGS) && PhysicsRule.FALLING_TREES.on())
                queue(w.level(), w.pos(), w.state(), Vec3.ZERO, false);
        }));
        own(Bodies.IMPACT.on(h -> {
            if (h.other() == null && strikes.size() < 48 && PhysicsRule.FALLING_TREES.on())
                strikes.add(new Strike(h.body().level(), h.point(), h.normal().scale(-1)));
        }));
    }

    @Override public void onDetach(MinecraftServer server) {
        NeoForge.EVENT_BUS.unregister(this);
        pending.clear();
        strikes.clear();
        resting.clear();
        restored = false;
    }

    @SubscribeEvent public void chop(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getState().is(BlockTags.LOGS)
                && PhysicsRule.FALLING_TREES.on())
            queue(level, event.getPos(), event.getState(), event.getPlayer().getLookAngle(), true);
    }

    @SubscribeEvent public void blast(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !PhysicsRule.FALLING_TREES.on()
                || !PhysicsRule.TERRAIN.on() || !event.getExplosion().interactsWithBlocks()) return;
        int checked = 0;
        for (BlockPos pos : event.getAffectedBlocks()) {
            if (++checked > 512 || pending.size() >= 24) break;
            if (!level.hasChunkAt(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (state.is(BlockTags.LOGS)) queue(level, pos, state, pos.getCenter().subtract(event.getExplosion().center()), false);
        }
    }

    private void queue(ServerLevel level, BlockPos pos, BlockState trunk, Vec3 direction, boolean player) {
        if (pending.size() >= 24 || BlockPiece.realLevel(level) != level || FarZone.far(pos)
                || !player && !PhysicsRule.TERRAIN.on() || !natural(trunk)
                || BuildingManager.get(level).at(pos) != null) return;
        // Require a short rooted stump even when the base was just destroyed by the same blast.
        for (int d = 1; d <= 4; d++) {
            BlockPos below = pos.below(d);
            if (!level.hasChunkAt(below)) return;
            BlockState s = level.getBlockState(below);
            if (s.is(BlockTags.DIRT)) {
                pending.add(new Cut(level, pos.immutable(), trunk, direction, player));
                return;
            }
            if (!s.is(trunk.getBlock()) && !s.isAir()) return;
        }
    }

    private static boolean natural(BlockState s) {
        return s.is(BlockTags.LOGS) && s.hasProperty(BlockStateProperties.AXIS)
                && s.getValue(BlockStateProperties.AXIS) == Direction.Axis.Y && !s.hasBlockEntity();
    }

    @Update(interval = 1)
    public void update(MinecraftServer server) {
        if (!PhysicsRule.FALLING_TREES.on()) {
            pending.clear();
            strikes.clear();
            restored = false;
            resting.clear();
            return;
        }
        if (!restored) {
            for (ServerLevel level : server.getAllLevels()) if ("builtin".equals(Bodies.backend(level)))
                for (RigidBody body : Bodies.kept(level, TAG)) resting.put(body, 0);
            restored = true;
        }
        int active = 0;
        for (var it = resting.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            RigidBody body = entry.getKey();
            if (!body.active()) { it.remove(); continue; }
            if (!body.asleep()) { active++; entry.setValue(0); continue; }
            int delay = REST.get(this) * 20;
            if (delay == 0 || !body.level().hasChunkAt(BlockPos.containing(body.center()))) continue;
            int ticks = entry.getValue() + 1;
            entry.setValue(ticks);
            if (ticks == delay && recycle(body)) it.remove();
        }
        if (pending.isEmpty()) { strikes.clear(); return; }
        var cuts = List.copyOf(pending);
        pending.clear();
        int scans = 0;
        for (Cut cut : cuts) {
            if (active >= LIMIT.get(this) || scans >= 4) break;
            ServerLevel level = cut.level;
            if (server.getLevel(level.dimension()) != level || !level.hasChunkAt(cut.pos)
                    || !level.getBlockState(cut.pos).isAir() || !cut.player && !PhysicsRule.TERRAIN.on()
                    || !"builtin".equals(Bodies.backend(level)) || !Bodies.available(level)) continue;
            if (!level.getBlockState(cut.pos.above()).is(cut.trunk.getBlock())) continue;
            scans++;
            if (fall(cut)) active++;
        }
        strikes.clear();
    }

    private boolean fall(Cut cut) {
        ServerLevel level = cut.level;
        BlockPos base = cut.pos.above();
        var buildings = BuildingManager.get(level);
        var logs = new LinkedHashSet<BlockPos>();
        var extras = new LinkedHashSet<BlockPos>();
        var todo = new ArrayDeque<BlockPos>();
        logs.add(base);
        todo.add(base);
        while (!todo.isEmpty()) {
            BlockPos p = todo.removeFirst();
            if (buildings.at(p) != null || p.distManhattan(base) > 32) return false;
            for (Direction d : DIRECTIONS) {
                BlockPos q = p.relative(d);
                if (logs.contains(q)) continue;
                if (!level.hasChunkAt(q)) return false;
                BlockState s = level.getBlockState(q);
                if (s.is(BlockTags.LOGS)) {
                    if (!s.is(cut.trunk.getBlock()) || q.getY() < base.getY() || logs.size() >= 32
                            || Math.abs(q.getX()-base.getX()) > 3 || Math.abs(q.getZ()-base.getZ()) > 3) return false;
                    if (q.getY() == base.getY() && !q.equals(base) && !level.getBlockState(q.below()).isAir()) return false;
                    logs.add(q);
                    todo.addLast(q);
                } else if (attachment(s)) {
                    if (buildings.at(q) != null || extras.size() >= 12) return false;
                    extras.add(q);
                } else if (!s.isAir() && !s.is(BlockTags.LEAVES) && !s.canBeReplaced()) return false;
            }
        }
        if (logs.size() < 2 || buildings.at(cut.pos) != null) return false;
        // Do not tear a support from a wall, a rooted fence line or a neighbouring hive stand.
        for (BlockPos p : extras) {
            for (Direction d : DIRECTIONS) {
                BlockPos q = p.relative(d);
                if (logs.contains(q) || extras.contains(q)) continue;
                if (!level.hasChunkAt(q)) return false;
                BlockState side = level.getBlockState(q);
                if (!side.isAir() && !side.is(BlockTags.LEAVES) && !side.canBeReplaced()
                        && !side.is(Blocks.VINE)) return false;
            }
        }
        var cells = new LinkedHashSet<>(logs);
        cells.addAll(extras);
        var visual = new HashSet<Block>();
        var front = new ArrayList<>(logs);
        int leaves = 0;
        for (int distance = 1; distance <= 3 && leaves < 96; distance++) {
            var next = new ArrayList<BlockPos>();
            for (BlockPos p : front) for (Direction d : DIRECTIONS) {
                BlockPos q = p.relative(d);
                if (leaves >= 96 || cells.contains(q) || !level.hasChunkAt(q)) continue;
                BlockState s = level.getBlockState(q);
                if (!s.is(BlockTags.LEAVES) || !s.hasProperty(LeavesBlock.PERSISTENT)
                        || s.getValue(LeavesBlock.PERSISTENT) || !s.hasProperty(LeavesBlock.DISTANCE)
                        || s.getValue(LeavesBlock.DISTANCE) != distance || buildings.at(q) != null) continue;
                boolean shared = false;
                for (Direction side : DIRECTIONS) {
                    BlockPos n = q.relative(side);
                    if (!level.hasChunkAt(n) || !logs.contains(n) && level.getBlockState(n).is(BlockTags.LOGS)) { shared = true; break; }
                }
                if (shared) continue;
                cells.add(q);
                visual.add(s.getBlock());
                next.add(q);
                leaves++;
            }
            front = next;
        }
        if (leaves < 6) return false;
        for (BlockPos p : cells) if (level.getBlockState(p).getDestroySpeed(level,p) < 0) return false;
        Vec3 dir = cut.direction;
        if (dir.lengthSqr() < 1e-6) {
            double best = 16;
            for (Strike hit : strikes) if (hit.level == level && hit.point.distanceToSqr(cut.pos.getCenter()) < best) {
                best = hit.point.distanceToSqr(cut.pos.getCenter());
                dir = hit.direction;
            }
        }
        Vec3 heading = new Vec3(dir.x,0,dir.z).normalize();
        if (heading.lengthSqr() < .5) heading = new Vec3(1,0,0);
        Vec3 spin = new Vec3(heading.z,0,-heading.x).scale(.85);
        var lifted = Bodies.lift(this,level,cells, b -> b.keep(TAG).decorative(visual));
        for (RigidBody body : lifted) {
            Vec3 lever = body.center().subtract(Vec3.atBottomCenterOf(base));
            body.velocity(spin.cross(lever), spin);
            resting.put(body, 0);
        }
        return !lifted.isEmpty();
    }

    private static boolean attachment(BlockState s) {
        return s.is(Blocks.BEE_NEST) || s.is(Blocks.BEEHIVE) || s.is(Blocks.VINE)
                || s.is(BlockTags.WOODEN_FENCES);
    }

    private static boolean recycle(RigidBody body) {
        if (body.pieces().size() != 1 || !body.parts().isEmpty()) return false;
        BlockPiece piece = body.pieces().getFirst();
        var drops = new LinkedHashMap<Block,Integer>();
        var leaves = new LinkedHashMap<Vec3,BlockState>();
        boolean[] keep = {false};
        piece.each((cell, state) -> {
            if (state.is(BlockTags.LOGS)) drops.merge(state.getBlock(),1,Integer::sum);
            else if (state.is(BlockTags.LEAVES) && leaves.size() < 12) leaves.put(piece.world(cell),state);
            else if (!state.is(BlockTags.LEAVES) && !state.is(Blocks.VINE)) keep[0] = true;
        });
        // Never discard a hive, a container or a subsequently attached structure.
        if (keep[0] || drops.isEmpty()) return false;
        ServerLevel level = body.level();
        BlockPos pos = BlockPos.containing(body.center());
        body.close();
        if (level.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS))
            drops.forEach((block,count) -> Block.popResource(level,pos,new ItemStack(block,count)));
        leaves.forEach((at,state) -> level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                at.x,at.y,at.z,3,.2,.2,.2,.04));
        return true;
    }
}
