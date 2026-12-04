package lordera.combat;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Footing;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.client.ClientInputs;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.DigTask;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import com.gaodynasty.gdynworld.internal.npc.task.Task;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSite;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Script(defaultOn = true)
public class CombatForestry extends NpcScript {
    private static final String NO_TREES = "fail.lordera_combat.forestry.no_trees";
    private static final String NO_ACCESS = "fail.lordera_combat.forestry.no_access";
    private static final int AREA_RADIUS = 20;
    private static final int MAX_TREES = 24;
    private static final int MAX_LOGS = 256;
    private static final int HORIZONTAL_LIMIT = 8;
    private static final int VERTICAL_LIMIT = 32;
    private static final Comparator<BlockPos> BY_HEIGHT = Comparator.comparingInt(BlockPos::getY);

    @Effect(button = false, tags = "gather", color = 0xFF80BE57, castFx = "", body = {})
    public static class FellTree extends Skill<GdynNpc> {
        @Override
        public void cast(SkillTarget target) {
            var casters = target.participants(GdynNpc.class);
            if (casters.isEmpty()) return;
            var player = casters.player();
            ServerLevel level = casters.level();
            BlockPos center = casters.first().blockPosition();
            UUID issuer = player == null ? null : player.getUUID();
            List<ForestOrder> orders = casters.tasks(ForestOrder.class, order -> true);
            for (ForestOrder order : orders) {
                if (order.center.distSqr(center) > 16 || !java.util.Objects.equals(order.issuer, issuer)) continue;
                casters.join(order, casters.all());
                return;
            }
            Set<BlockPos> reserved = new HashSet<>();
            for (ForestOrder order : orders) order.collectReserved(center, reserved);
            for (Task task : casters.tasks(Task.class,
                    t -> !(t instanceof ForestOrder) && t instanceof WorkSite site && site.kind() == WorkSite.Kind.DIG)) {
                for (BlockPos pos : ((WorkSite) task).remaining()) {
                    int span = AREA_RADIUS + HORIZONTAL_LIMIT;
                    if (Math.abs(pos.getX() - center.getX()) <= span && Math.abs(pos.getZ() - center.getZ()) <= span) {
                        reserved.add(pos);
                    }
                }
            }
            List<Tree> trees = findTrees(level, center, reserved, player);
            if (trees.isEmpty()) {
                casters.fail(NO_TREES);
                return;
            }
            ForestOrder order = WorkSites.get(level).add(new ForestOrder(level, center, trees, issuer));
            casters.join(order, casters.all());
        }
    }

    private static List<Tree> findTrees(ServerLevel level, BlockPos center, Set<BlockPos> reserved,
                                       net.minecraft.server.level.ServerPlayer player) {
        List<BlockPos> surfaces = new ArrayList<>();
        for (int dx = -AREA_RADIUS; dx <= AREA_RADIUS; dx++) {
            for (int dz = -AREA_RADIUS; dz <= AREA_RADIUS; dz++) {
                if (dx * dx + dz * dz > AREA_RADIUS * AREA_RADIUS) continue;
                BlockPos column = center.offset(dx, 0, dz);
                if (!level.hasChunkAt(column) || !level.getWorldBorder().isWithinBounds(column)) continue;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ()) - 1;
                if (Math.abs(top - center.getY()) > VERTICAL_LIMIT) continue;
                BlockPos log = column.atY(top);
                if (!reserved.contains(log) && isLog(level, log)) surfaces.add(log);
            }
        }
        surfaces.sort(Comparator.comparingInt(pos -> {
            int x = pos.getX() - center.getX(), z = pos.getZ() - center.getZ();
            return x * x + z * z;
        }));
        List<Tree> trees = new ArrayList<>();
        Set<BlockPos> scanned = new HashSet<>(reserved);
        for (BlockPos log : surfaces) {
            if (scanned.contains(log)) continue;
            Block species = level.getBlockState(log).getBlock();
            Set<BlockPos> logs = collect(level, log, species, scanned);
            if (logs.isEmpty() || logs.stream().anyMatch(reserved::contains) || !hasCrown(level, logs)) continue;
            if (player != null && logs.stream().anyMatch(pos -> !level.mayInteract(player, pos))) continue;
            int baseY = logs.stream().min(BY_HEIGHT).orElseThrow().getY();
            List<Vec3> stands = standingPlaces(level, logs, baseY);
            if (stands.isEmpty()) continue;
            trees.add(new Tree(logs.stream().sorted(BY_HEIGHT.reversed()).toList(), stands, species));
            if (trees.size() == MAX_TREES) break;
        }
        return trees;
    }

    private static boolean isLog(ServerLevel level, BlockPos pos) {
        return level.hasChunkAt(pos) && level.getWorldBorder().isWithinBounds(pos) && level.getBlockState(pos).is(BlockTags.LOGS);
    }

    private static Set<BlockPos> collect(ServerLevel level, BlockPos origin, Block species, Set<BlockPos> scanned) {
        Set<BlockPos> logs = new LinkedHashSet<>();
        Set<BlockPos> seen = new HashSet<>();
        var todo = new ArrayDeque<BlockPos>();
        todo.add(origin);
        seen.add(origin);
        while (!todo.isEmpty()) {
            BlockPos at = todo.removeFirst();
            if (!isLog(level, at) || !level.getBlockState(at).is(species)) continue;
            scanned.add(at);
            if (logs.size() == MAX_LOGS || Math.abs(at.getX() - origin.getX()) > HORIZONTAL_LIMIT
                    || Math.abs(at.getZ() - origin.getZ()) > HORIZONTAL_LIMIT
                    || Math.abs(at.getY() - origin.getY()) > VERTICAL_LIMIT) return Set.of();
            logs.add(at);
            // 同一种原木的相邻树干和斜长枝干。树叶不会把两棵树连到一起。
            for (BlockPos near : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1))) {
                BlockPos next = near.immutable();
                if (seen.add(next)) todo.add(next);
            }
        }
        return logs;
    }

    private static boolean hasCrown(ServerLevel level, Set<BlockPos> logs) {
        for (BlockPos at : logs) {
            for (BlockPos near : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1))) {
                if (!level.hasChunkAt(near)) continue;
                var state = level.getBlockState(near);
                if (state.is(BlockTags.LEAVES) && (!state.hasProperty(LeavesBlock.PERSISTENT) || !state.getValue(LeavesBlock.PERSISTENT))) return true;
            }
        }
        return false;
    }

    private static List<Vec3> standingPlaces(ServerLevel level, Set<BlockPos> logs, int baseY) {
        Set<BlockPos> candidates = new LinkedHashSet<>();
        for (BlockPos at : logs) {
            if (at.getY() != baseY) continue;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos near = at.relative(side);
                if (!logs.contains(near) && level.hasChunkAt(near)) candidates.add(near);
            }
        }
        List<Vec3> stands = new ArrayList<>();
        for (BlockPos pos : candidates) {
            Vec3 feet = Footing.snap(level, Vec3.atBottomCenterOf(pos));
            if (feet != null && Math.abs(feet.y - baseY) <= 1.05
                    && level.getFluidState(BlockPos.containing(feet.add(0, 0.05, 0))).isEmpty()) stands.add(feet);
        }
        return stands;
    }

    private static final class Tree {
        final ArrayDeque<BlockPos> logs;
        final List<Vec3> stands;
        final Block species;
        boolean assigned;

        Tree(List<BlockPos> logs, List<Vec3> stands, Block species) {
            this.logs = new ArrayDeque<>(logs);
            this.stands = stands;
            this.species = species;
        }
    }

    private static final class ForestOrder extends Task implements WorkSite {
        private final BlockPos center;
        private final List<Tree> trees;
        private final UUID issuer;
        private final Set<Integer> workers = new HashSet<>();

        ForestOrder(ServerLevel level, BlockPos center, List<Tree> trees, UUID issuer) {
            super(level, new Key("lordera_combat:fell_area", center));
            this.center = center;
            this.trees = trees;
            this.issuer = issuer;
        }

        void collectReserved(BlockPos nearby, Set<BlockPos> out) {
            int dx = center.getX() - nearby.getX(), dz = center.getZ() - nearby.getZ();
            int span = 2 * (AREA_RADIUS + HORIZONTAL_LIMIT);
            if (Math.abs(dx) > span || Math.abs(dz) > span) return;
            for (Tree tree : trees) out.addAll(tree.logs);
        }

        Tree claim(GdynNpc npc, Set<Tree> skipped) {
            Tree nearest = null;
            double best = Double.POSITIVE_INFINITY;
            for (Tree tree : trees) {
                if (tree.logs.isEmpty() || tree.assigned || skipped.contains(tree)) continue;
                for (Vec3 stand : tree.stands) {
                    double distance = npc.position().distanceToSqr(stand);
                    if (distance >= best) continue;
                    best = distance;
                    nearest = tree;
                }
            }
            if (nearest != null) nearest.assigned = true;
            return nearest;
        }

        @Override public boolean finished() { return trees.stream().allMatch(tree -> tree.logs.isEmpty()); }
        @Override protected NpcTask behaviour(GdynNpc npc) { return newTask(); }
        @Override public UUID id() { return id; }
        @Override public Kind kind() { return Kind.DIG; }
        @Override public boolean isFinished() { return ended(); }
        @Override public NpcTask newTask() { return new Chop(this, level); }
        @Override public Set<Integer> workerIds() { return Set.copyOf(workers); }
        @Override public void join(GdynNpc npc) { workers.add(npc.getId()); }
        @Override public void leave(GdynNpc npc) { workers.remove(npc.getId()); }

        @Override
        public List<BlockPos> remaining() {
            List<BlockPos> logs = new ArrayList<>();
            for (Tree tree : trees) logs.addAll(tree.logs);
            return logs;
        }

        void refreshMarks() {
            // 同 ID 更新现有工地，走原有的十刻批量同步。
            if (!ended()) WorkSites.get(level).add(this);
        }
    }

    private static final class Chop implements NpcTask {
        private final ForestOrder order;
        private final ServerLevel level;
        private final Set<Tree> skipped = new HashSet<>();
        private Tree tree;
        private List<Vec3> approaches;
        private int nextApproach;
        private BlockPos log;
        private float progress;
        private int crack = -1;
        private Vec3 stand;
        private double bestDistance;
        private int ticksWithoutApproach;

        Chop(ForestOrder order, ServerLevel level) {
            this.order = order;
            this.level = level;
        }

        @Override public WorkSite workSite() { return order; }
        @Override public void start(GdynNpc npc) { order.join(npc); }

        private void findStand(GdynNpc npc) {
            stand = null;
            while (nextApproach < approaches.size()) {
                Vec3 candidate = approaches.get(nextApproach++);
                double distance = npc.position().distanceToSqr(candidate);
                if (distance > 1) {
                    var path = npc.getNavigation().createPath(BlockPos.containing(candidate), 0);
                    if (path == null || !path.canReach() || !npc.getNavigation().moveTo(path, 1)) continue;
                }
                stand = candidate;
                bestDistance = distance;
                ticksWithoutApproach = 0;
                return;
            }
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (order.ended() || npc.level() != level) return true;
            if (tree == null) {
                tree = order.claim(npc, skipped);
                if (tree == null) {
                    if (order.trees.stream().anyMatch(next -> !next.logs.isEmpty() && !skipped.contains(next))) return false;
                    if (!order.finished()) npc.fail(NO_ACCESS);
                    return true;
                }
                approaches = tree.stands.stream().sorted(Comparator.comparingDouble(npc.position()::distanceToSqr)).toList();
                nextApproach = 0;
                findStand(npc);
            }
            if (stand == null) {
                skipped.add(tree);
                release(npc);
                return false;
            }
            double distance = npc.position().distanceToSqr(stand);
            if (distance > 2.25) {
                if (distance < bestDistance - 0.25) {
                    bestDistance = distance;
                    ticksWithoutApproach = 0;
                }
                if (npc.getNavigation().isDone() || ++ticksWithoutApproach >= 100) findStand(npc);
                return false;
            }

            npc.getNavigation().stop();
            log = tree.logs.getFirst();
            if (!level.hasChunkAt(log) || !level.getWorldBorder().isWithinBounds(log)) {
                skipped.add(tree);
                release(npc);
                return false;
            }
            var state = level.getBlockState(log);
            if (!state.is(tree.species) || state.getDestroySpeed(level, log) < 0) {
                completeLog(npc);
                return false;
            }
            // 站在树脚采完整棵树，破坏进度、掉落与耐久走项目已有的挖掘路径。
            npc.getLookControl().setLookAt(Vec3.atCenterOf(log));
            progress += DigTask.progressPerTick(npc, level, log, state);
            DigTask.digEffects(npc, level, log, state);
            int stage = Math.min(9, (int) (progress * 10));
            if (stage != crack) {
                level.destroyBlockProgress(npc.getId(), log, stage);
                crack = stage;
            }
            if (progress >= 1) {
                DigTask.breakBlock(npc, level, log, state);
                if (!level.getBlockState(log).is(tree.species)) CombatStats.awardXp(npc, 1);
                completeLog(npc);
            }
            return false;
        }

        private void completeLog(GdynNpc npc) {
            tree.logs.removeFirst();
            order.refreshMarks();
            clearCrack(npc);
            if (tree.logs.isEmpty()) release(npc);
        }

        private void clearCrack(GdynNpc npc) {
            if (log != null) level.destroyBlockProgress(npc.getId(), log, -1);
            log = null;
            progress = 0;
            crack = -1;
        }

        private void release(GdynNpc npc) {
            if (tree != null) tree.assigned = false;
            tree = null;
            stand = null;
            clearCrack(npc);
            npc.getNavigation().stop();
        }

        @Override public void stop(GdynNpc npc) {
            release(npc);
            order.leave(npc);
        }
        @Override public boolean succeeded() { return order.finished(); }
        @Override public NpcActivity activity() {
            return log != null ? NpcActivity.DIGGING : tree != null ? NpcActivity.MOVING : NpcActivity.IDLE;
        }
    }

    public static class Client extends ClientScript {
        @Override
        public void init() {
            ClientInputs.bindKey(org.lwjgl.glfw.GLFW.GLFW_KEY_T, org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL,
                    "CombatForestry.FellTree");
        }
    }
}
