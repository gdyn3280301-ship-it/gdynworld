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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

import java.util.*;

/**
 * 树木倾倒：支持 26 邻接斜向树枝（大橡树/金合欢/樱花树完整倾倒）与完整树冠（distance <= 6），
 * 倒下触地瞬间立即碎裂破坏并弹出掉落物，不留卡顿残骸。
 */
@Script(defaultOn = true)
public class FallingTrees extends RuleScript {
    private static final String TAG = "core:fallen_tree";
    private static final Direction[] DIRECTIONS = Direction.values();
    static final Param<Integer> LIMIT = Param.integer("maxFallingTrees", 6).range(1, 12).step(1).label("param.gdynworld.trees.limit");
    /** 倒下触地后是否立刻碎裂破坏（true=触地即破；false=等待静置再回收）。 */
    static final Param<Boolean> SHATTER_ON_LAND = Param.bool("shatter_on_land", true).label("param.gdynworld.trees.shatter");

    private record Cut(ServerLevel level, BlockPos pos, BlockState trunk, Vec3 direction, boolean player) {}
    private record Strike(ServerLevel level, Vec3 point, Vec3 direction) {}
    private final List<Cut> pending = new ArrayList<>();
    private final List<Strike> strikes = new ArrayList<>();
    private final Map<RigidBody, Integer> fallingAge = new IdentityHashMap<>();
    private final Set<RigidBody> toShatter = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean restored;

    @Override public void onAttach(MinecraftServer server) {
        listen(BlockEvent.BreakEvent.class, this::chop);
        listen(ExplosionEvent.Detonate.class, this::blast);
        own(Damages.WORN.on(w -> {
            if (w.after() >= 1 && w.state().is(BlockTags.LOGS) && PhysicsRule.FALLING_TREES.on())
                queue(w.level(), w.pos(), w.state(), Vec3.ZERO, false);
        }));
        own(Bodies.IMPACT.on(h -> {
            if (!PhysicsRule.FALLING_TREES.on()) return;
            RigidBody b = h.body();
            if (h.other() == null && strikes.size() < 48)
                strikes.add(new Strike(b.level(), h.point(), h.normal().scale(-1)));
            // 倒树落地：倾倒满 8 刻或已倾斜 > 35° 后一撞地即标记立刻碎裂
            if (SHATTER_ON_LAND.get(this) && fallingAge.containsKey(b)) {
                int age = fallingAge.getOrDefault(b, 0);
                Vec3 up = b.pose().rotate(new Vec3(0, 1, 0));
                if (age >= 8 && (up.y < 0.82 || age >= 22)) {
                    toShatter.add(b);
                }
            }
        }));
    }

    @Override public void onDetach(MinecraftServer server) {
        pending.clear();
        strikes.clear();
        fallingAge.clear();
        toShatter.clear();
        restored = false;
    }

    private void chop(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getState().is(BlockTags.LOGS)
                && PhysicsRule.FALLING_TREES.on())
            queue(level, event.getPos(), event.getState(), event.getPlayer().getLookAngle(), true);
    }

    private void blast(ExplosionEvent.Detonate event) {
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
        // 向下最多找 8 格树根（兼容砍半腰、泥巴/沙地/草方块/雪下泥土）
        for (int d = 1; d <= 8; d++) {
            BlockPos below = pos.below(d);
            if (!level.hasChunkAt(below)) return;
            BlockState s = level.getBlockState(below);
            if (s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.MUD) || s.is(Blocks.MUDDY_MANGROVE_ROOTS)) {
                pending.add(new Cut(level, pos.immutable(), trunk, direction, player));
                return;
            }
            if (!s.is(trunk.getBlock()) && !s.isAir() && !s.is(BlockTags.LEAVES)) return;
        }
    }

    private static boolean natural(BlockState s) {
        return s.is(BlockTags.LOGS) && !s.hasBlockEntity();
    }

    @Update(interval = 1)
    public void update(MinecraftServer server) {
        if (!PhysicsRule.FALLING_TREES.on()) {
            pending.clear();
            strikes.clear();
            restored = false;
            fallingAge.clear();
            toShatter.clear();
            return;
        }
        if (!restored) {
            for (ServerLevel level : server.getAllLevels()) if ("builtin".equals(Bodies.backend(level)))
                for (RigidBody body : Bodies.kept(level, TAG)) fallingAge.put(body, 20);
            restored = true;
        }
        int active = 0;
        for (var it = fallingAge.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            RigidBody body = entry.getKey();
            if (!body.active()) { toShatter.remove(body); it.remove(); continue; }
            int age = entry.getValue() + 1;
            entry.setValue(age);

            boolean tiltedDown = body.pose().rotate(new Vec3(0, 1, 0)).y < 0.35 && age >= 12;
            boolean shouldBreak = toShatter.remove(body) || tiltedDown || (body.asleep() && age >= 10) || age >= 160;
            if (shouldBreak && shatter(body)) {
                it.remove();
            } else {
                active++;
            }
        }
        if (pending.isEmpty()) { strikes.clear(); return; }
        var cuts = List.copyOf(pending);
        pending.clear();
        int scans = 0;
        for (Cut cut : cuts) {
            if (active >= LIMIT.get(this) || scans >= 6) break;
            ServerLevel level = cut.level;
            if (server.getLevel(level.dimension()) != level || !level.hasChunkAt(cut.pos)
                    || !level.getBlockState(cut.pos).isAir() || !cut.player && !PhysicsRule.TERRAIN.on()
                    || !"builtin".equals(Bodies.backend(level)) || !Bodies.available(level)) continue;
            // 支持正上方或斜上方相连的树干（金合欢/大橡树）
            BlockPos start = findUpperTrunk(level, cut.pos, cut.trunk.getBlock());
            if (start == null) continue;
            scans++;
            if (fall(cut, start)) active++;
        }
        strikes.clear();
    }

    private static BlockPos findUpperTrunk(ServerLevel level, BlockPos cutPos, Block logBlock) {
        if (level.getBlockState(cutPos.above()).is(logBlock)) return cutPos.above();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                BlockPos q = cutPos.offset(dx, 1, dz);
                if (level.hasChunkAt(q) && level.getBlockState(q).is(logBlock)) return q;
            }
        }
        return null;
    }

    private boolean fall(Cut cut, BlockPos base) {
        ServerLevel level = cut.level;
        var buildings = BuildingManager.get(level);
        var logs = new LinkedHashSet<BlockPos>();
        var extras = new LinkedHashSet<BlockPos>();
        var todo = new ArrayDeque<BlockPos>();
        logs.add(base);
        todo.add(base);

        // 26 邻接 BFS 扫描完整树干与斜向分叉（最多 96 格原木，水平半径 7 格）
        while (!todo.isEmpty()) {
            BlockPos p = todo.removeFirst();
            if (buildings.at(p) != null || p.distManhattan(base) > 48) return false;
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos q = p.offset(dx, dy, dz);
                        if (logs.contains(q) || !level.hasChunkAt(q)) continue;
                        BlockState s = level.getBlockState(q);
                        if (s.is(cut.trunk.getBlock())) {
                            if (q.getY() < base.getY() || logs.size() >= 96
                                    || Math.abs(q.getX() - base.getX()) > 7 || Math.abs(q.getZ() - base.getZ()) > 7) return false;
                            // 若同一高度另有一根落地树干（2x2 巨树只砍了 1 格），仍需先砍断其余树基
                            if (q.getY() == base.getY() && !q.equals(base)
                                    && level.getBlockState(q.below()).is(cut.trunk.getBlock())) return false;
                            logs.add(q);
                            todo.addLast(q);
                        } else if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1 && attachment(s)) {
                            if (buildings.at(q) == null && extras.size() < 20) extras.add(q);
                        }
                    }
                }
            }
        }
        if (logs.size() < 2 || buildings.at(cut.pos) != null) return false;

        var cells = new LinkedHashSet<>(logs);
        cells.addAll(extras);
        var visual = new HashSet<Block>();
        var front = new ArrayList<>(logs);
        int leaves = 0;
        // 完整树冠扫描（distance <= 6，上限 320 格，不留空中残叶）
        for (int distance = 1; distance <= 6 && leaves < 320; distance++) {
            var next = new ArrayList<BlockPos>();
            for (BlockPos p : front) for (Direction d : DIRECTIONS) {
                BlockPos q = p.relative(d);
                if (leaves >= 320 || cells.contains(q) || !level.hasChunkAt(q)) continue;
                BlockState s = level.getBlockState(q);
                if (!s.is(BlockTags.LEAVES) || !s.hasProperty(LeavesBlock.PERSISTENT)
                        || s.getValue(LeavesBlock.PERSISTENT) || !s.hasProperty(LeavesBlock.DISTANCE)
                        || s.getValue(LeavesBlock.DISTANCE) != distance || buildings.at(q) != null) continue;
                boolean shared = false;
                for (Direction side : DIRECTIONS) {
                    BlockPos n = q.relative(side);
                    if (!level.hasChunkAt(n) || (!logs.contains(n) && level.getBlockState(n).is(BlockTags.LOGS))) {
                        shared = true;
                        break;
                    }
                }
                if (shared) continue;
                cells.add(q);
                visual.add(s.getBlock());
                next.add(q);
                leaves++;
            }
            front = next;
        }
        if (leaves < 4) return false;
        for (BlockPos p : cells) if (level.getBlockState(p).getDestroySpeed(level, p) < 0) return false;

        Vec3 dir = cut.direction;
        if (dir.lengthSqr() < 1e-6) {
            double best = 16;
            for (Strike hit : strikes) if (hit.level == level && hit.point.distanceToSqr(cut.pos.getCenter()) < best) {
                best = hit.point.distanceToSqr(cut.pos.getCenter());
                dir = hit.direction;
            }
        }
        Vec3 heading = new Vec3(dir.x, 0, dir.z).normalize();
        if (heading.lengthSqr() < 0.5) heading = new Vec3(1, 0, 0);
        // 给定明确的初始倾倒角速度，保证树一定会利落倒下去
        Vec3 spin = new Vec3(heading.z, 0, -heading.x).scale(1.15);
        var lifted = Bodies.lift(this, level, cells, b -> b.keep(TAG).decorative(visual));
        for (RigidBody body : lifted) {
            Vec3 lever = body.center().subtract(Vec3.atBottomCenterOf(base));
            body.velocity(spin.cross(lever), spin);
            fallingAge.put(body, 0);
        }
        return !lifted.isEmpty();
    }

    private static boolean attachment(BlockState s) {
        return s.is(Blocks.BEE_NEST) || s.is(Blocks.BEEHIVE) || s.is(Blocks.VINE)
                || s.is(BlockTags.WOODEN_FENCES);
    }

    /** 倒下触地瞬间立即碎裂破坏：弹出全部木头与附着物掉落，并爆发木屑+树叶粒子。 */
    private static boolean shatter(RigidBody body) {
        if (!body.active() || body.pieces().isEmpty()) return true;
        ServerLevel level = body.level();
        Vec3 center = body.center();
        BlockPos dropPos = BlockPos.containing(center);
        if (!level.hasChunkAt(dropPos)) return false;

        var drops = new LinkedHashMap<Block, Integer>();
        var particles = new LinkedHashMap<Vec3, BlockState>();
        for (BlockPiece piece : body.pieces()) {
            piece.each((cell, state) -> {
                if (state.is(BlockTags.LOGS) || attachment(state)) {
                    drops.merge(state.getBlock(), 1, Integer::sum);
                    if (particles.size() < 24) particles.put(piece.world(cell), state);
                } else if (state.is(BlockTags.LEAVES) && particles.size() < 24) {
                    particles.put(piece.world(cell), state);
                }
            });
        }

        body.close();
        level.playSound(null, center.x, center.y, center.z,
                SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 1.0F, 0.78F);
        if (level.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)) {
            drops.forEach((block, count) -> Block.popResource(level, dropPos, new ItemStack(block, count)));
        }
        particles.forEach((at, state) -> level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, state),
                at.x, at.y, at.z, 4, 0.3, 0.3, 0.3, 0.08));
        return true;
    }
}
