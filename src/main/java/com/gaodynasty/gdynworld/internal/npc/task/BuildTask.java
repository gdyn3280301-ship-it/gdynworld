package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * 在共享的 {@link BuildOrder} 上建造。建造者先走到工地，进入待建区域附近后每隔数个游戏刻从背包取材料放置一个方块，优先放最低层。无需走到每个格位旁边，因此也可以建造高处和悬空部分，
 * 多名建造者也无需争抢站位。
 * <p>
 * 每个方块仍然以原版的方式走：背包里有一条，NeoForge的方块位置事件(否决退款),{@code setPlacedBy},放置声音和游戏事件。有人站在那里的格位被跳过，
 * 直到他们离开(没有人被推),建筑者自己走出未建的格位。
 */
public class BuildTask implements com.gaodynasty.gdynworld.internal.npc.ai.Node {
    /**
     * 距离从建筑师在其中工作的格位中水平距离：其原版方块范围 (方块_互动_范围属性) 加上这么多，因为建筑工地是整体工作的。
     */
    static final double SITE_EXTRA = 1.5;
    /** 建筑师工作的垂直距离 (高楼). */
    static final double WORK_HEIGHT = 24.0;
    static double workRange(GdynNpc npc) {
        return npc.blockReach() + SITE_EXTRA;
    }

    /** 同一建造者连续放置两个方块之间的间隔，单位为游戏刻。 */
    private static final int PLACE_INTERVAL = 8;
    private static final int STUCK_LIMIT = 60;
    private static final int RETRY_DELAY = 40;
    /** 当整个站点都没有放置任何东西这么长 (30秒) 时，放弃。 */
    private static final int STALL_LIMIT = 600;

    private final BuildOrder order;
    private final Map<BlockPos, Long> skipUntil = new HashMap<>();
    @Nullable
    private BlockPos walkTarget;
    @Nullable
    private BlockPos lastPlaced;
    @Nullable
    private BlockPos aside;
    @Nullable
    private BlockPos current;
    private boolean working;
    private String phase = "";
    /** 游戏时间，它没有材料，或者 -1. */
    private long waitingSince = -1;
    /** 一个没有材料的建筑师在工场上等待多久 (2 分钟). */
    private static final int MATERIAL_WAIT = 20 * 60 * 2;
    /** 调度派来的取料活（在这个任务里面跑，跑完接着建），或 null。从哪拿、拿多少都是调度定的，这里不知道仓库。 */
    @Nullable
    private com.gaodynasty.gdynworld.internal.npc.ai.Node fetch;

    /** 开始 / 停止等料：通知调度（工地的取料需求只在有人等料时算）。 */
    private void waiting(GdynNpc npc, long since) {
        if ((waitingSince >= 0) != (since >= 0) && npc.level() instanceof net.minecraft.server.level.ServerLevel level) {
            com.gaodynasty.gdynworld.internal.economy.Logistics.touchSite(level, order.id(), null);
        }
        waitingSince = since;
    }

    /** 在等材料（调度据此给这个工地派取料的活）。 */
    public boolean waitingForMaterial() {
        return waitingSince >= 0 && fetch == null;
    }
    private int cooldown;
    private int stuckTicks;
    private double bestDistance = Double.MAX_VALUE;
    /** 走到工地格位附近、让路：普通移动子树（带清路），不直接调原版导航。 */
    private com.gaodynasty.gdynworld.internal.npc.ai.Moves.Walker walker = new com.gaodynasty.gdynworld.internal.npc.ai.Moves.Walker(2);
    private final com.gaodynasty.gdynworld.internal.npc.ai.Moves.Walker asideWalker = new com.gaodynasty.gdynworld.internal.npc.ai.Moves.Walker(0);

    public BuildTask(BuildOrder order) {
        this.order = order;
    }

    public WorkSite workSite() {
        return order;
    }

    @Override
    public void start(GdynNpc npc) {
        npc.setPathPolicy(com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.DIG_AND_BRIDGE); // 工人清理他们的道路
        walker = new com.gaodynasty.gdynworld.internal.npc.ai.Moves.Walker(Math.max(1, (int) workRange(npc) - 2));
        order.join(npc);
    }

    private void stopWalking(GdynNpc npc) {
        walker.stop(npc);
        asideWalker.stop(npc);
    }

    @Override
    public void resumed(GdynNpc npc) {
        walker.resumed(npc);
        asideWalker.resumed(npc);
    }

    @Override
    public Status tick(GdynNpc npc) {
        return step(npc) ? Status.SUCCESS : Status.RUNNING;
    }

    private boolean step(GdynNpc npc) {
        ServerLevel level = order.level();
        long now = level.getGameTime();
        skipUntil.values().removeIf(until -> until <= now);

        if (fetch != null) {
            phase = "phase.gdynworld.fetching_materials";
            if (fetch.tick(npc) != Status.RUNNING) {
                fetch.stop(npc);
                fetch = null;
                npc.setPathPolicy(com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.DIG_AND_BRIDGE);
                waiting(npc, -1);
            }
            return false;
        }

        // 永远不要站在一个还要建造的格位里。
        if (order.overlapsPending(npc.getBoundingBox()) || aside != null) {
            phase = "phase.gdynworld.making_way";
            stepAside(npc);
            working = false;
            return false;
        }
        aside = null;

        // 播放放置动画时保留已选定的格位，期间无需每个游戏刻重新扫描。
        BlockPos next = working && cooldown > 1 && current != null && order.isPending(current)
                ? current : order.next(npc, skipUntil, workRange(npc), WORK_HEIGHT);
        current = next;
        if (next != null) {
            phase = "phase.gdynworld.placing";
            working = true;
            walkTarget = null;
            stopWalking(npc);
            npc.getLookControl().setLookAt(Vec3.atCenterOf(next));
            if (--cooldown > 0) {
                return false; // 与此同时，构建动画播放
            }
            cooldown = PLACE_INTERVAL;
            BlockState target = order.target(next);
            if (target != null && order.canPlaceNow(next, target) && order.needsSwap(next, target)) {
                DigTask.breakBlock(npc, level, next, level.getBlockState(next)); // 错误的方块首先
            }
            if (target != null && order.canPlaceNow(next, target) && place(npc, level, next, target)) {
                order.done(next);
                lastPlaced = next;
                npc.swing(InteractionHand.MAIN_HAND);
            } else {
                skipUntil.put(next, now + RETRY_DELAY);
            }
            return false;
        }

        working = false;
        if (!order.hasWorkFor(npc)) {
            // 任何材料都没有留下来：留在现场一段时间 (材料可能到达),然后离开。
            // 缺料：工地的需求由调度去撮合；派给我的取料活在这里领了就去（不知道、也不管料从哪来）。
            com.gaodynasty.gdynworld.internal.npc.ai.Node job = com.gaodynasty.gdynworld.internal.economy.Logistics.takeForSite(npc);
            if (job != null) {
                fetch = job;
                fetch.start(npc);
                return false;
            }
            phase = "phase.gdynworld.waiting_materials";
            if (waitingSince < 0) {
                waiting(npc, now);
            }
            stopWalking(npc);
            if (now - waitingSince > MATERIAL_WAIT) {
                npc.fail("fail.gdynworld.no_material");
                return true;
            }
            return false;
        }
        waiting(npc, -1);
        if (now - order.lastProgress() > STALL_LIMIT) {
            npc.fail("fail.gdynworld.build_stuck");
            return true; // 网站永远被困了。
        }
        // 在附近没有任何可安置的东西：走向最接近的可安置的格位。
        BlockPos far = order.nearestPlaceable(npc, skipUntil);
        if (far == null) {
            phase = "phase.gdynworld.waiting";
            stopWalking(npc); // 等 (e.g.有人站在路上)
            return false;
        }
        phase = "phase.gdynworld.walking_to_site";
        walkToward(npc, far, now);
        return false;
    }

    private void walkToward(GdynNpc npc, BlockPos cell, long now) {
        if (!cell.equals(walkTarget)) {
            walkTarget = cell;
            bestDistance = Double.MAX_VALUE;
            stuckTicks = 0;
        }
        double distance = horizontal(npc.position(), cell);
        boolean clearing = npc.getNavigation() instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation nav
                && nav.currentAction() != null;
        if (clearing || distance < bestDistance - 0.25) { // 清理道路是取得进展的
            bestDistance = distance;
            stuckTicks = 0;
        } else if (++stuckTicks > STUCK_LIMIT) {
            skipUntil.put(cell, now + RETRY_DELAY * 3); // 现在不能到达那里。先试试其他格位
            walkTarget = null;
            return;
        }
        asideWalker.stop(npc);
        walker.toward(npc, Vec3.atCenterOf(cell));
    }

    /** 走到未建的格位外的最接近的地方。 */
    private void stepAside(GdynNpc npc) {
        walker.stop(npc);
        if (aside != null) {
            Vec3 spot = Vec3.atBottomCenterOf(aside);
            if (npc.position().distanceToSqr(spot) > 0.6 * 0.6 && standable(order.level(), aside)
                    && asideWalker.toward(npc, spot) != Status.FAILURE) {
                return;   // 还在让路
            }
            asideWalker.stop(npc);
            aside = null;
            if (!order.overlapsPending(npc.getBoundingBox())) {
                return;   // 让开了
            }
        }
        ServerLevel level = order.level();
        BlockPos at = npc.blockPosition();
        double best = Double.MAX_VALUE;
        BlockPos.MutableBlockPos feet = new BlockPos.MutableBlockPos();
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    feet.set(at.getX() + dx, at.getY() + dy, at.getZ() + dz);
                    if (!standable(level, feet)) {
                        continue;
                    }
                    double d = feet.distToCenterSqr(npc.position());
                    if (d < best) {
                        best = d;
                        aside = feet.immutable();
                    }
                }
            }
        }
        if (aside != null) {
            asideWalker.toward(npc, Vec3.atBottomCenterOf(aside));
        }
    }

    private boolean standable(ServerLevel level, BlockPos feet) {
        if (!level.isLoaded(feet) || order.isPending(feet) || order.isPending(feet.above())) {
            return false;
        }
        BlockPos below = feet.below();
        return !level.getBlockState(below).getCollisionShape(level, below).isEmpty()
                && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
                && level.getFluidState(feet).isEmpty();
    }

    static double horizontal(Vec3 from, BlockPos cell) {
        double dx = cell.getX() + 0.5 - from.x, dz = cell.getZ() + 0.5 - from.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** 从背包中取出一个物品并放置方块。如果无法返回，则返回false。 */
    public static boolean place(GdynNpc npc, ServerLevel level, BlockPos pos, BlockState state) {
        var backpack = npc.backpack();
        int slot = -1;
        for (int i = 0; i < backpack.getSlots(); i++) {
            if (com.gaodynasty.gdynworld.internal.building.Dyeables.fits(backpack.getStackInSlot(i), state)) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            return false;
        }
        ItemStack item = backpack.extractItem(slot, 1, false);
        BlockSnapshot snapshot = BlockSnapshot.create(level.dimension(), level, pos);
        if (!level.setBlock(pos, state, Block.UPDATE_ALL)) {
            backpack.insertItem(slot, item, false);
            return false;
        }
        if (EventHooks.onBlockPlace(npc, snapshot, Direction.UP)) {
            snapshot.restore(Block.UPDATE_ALL); // 放置被拒绝时回滚操作并返还材料，例如被领地保护模组拦截。
            backpack.insertItem(slot, item, false);
            return false;
        }
        state.getBlock().setPlacedBy(level, pos, state, npc, item);
        SoundType sound = state.getSoundType(level, pos, npc);
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
        level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(npc, state));
        return true;
    }

    @Override
    public void stop(GdynNpc npc) {
        stopWalking(npc);
        if (fetch != null) {
            fetch.stop(npc);
            fetch = null;
        }
        order.leave(npc);
    }

    /** 只有在工作时，才会做动画， */
    @Override
    public String phase() {
        return phase;
    }

    @Override
    public NpcActivity activity() {
        return working ? NpcActivity.BUILDING : NpcActivity.MOVING;
    }

    @Override
    @Nullable
    public BlockPos displayTarget() {
        return working ? lastPlaced : walkTarget;
    }
}
