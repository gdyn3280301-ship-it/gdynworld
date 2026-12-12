package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 打破共享的 {@link DigOrder} 的方块，一次一个声称的方块，原版方式：
 * <ul>
 * <li>走进原版的路程，查看方块，摇摆。</li>
 * <li>破坏速度沿用玩家的计算规则，考虑工具速度、效率附魔对应的挖掘效率属性、急迫和挖掘疲劳、方块破坏速度属性，以及水下和离地状态。</li>
 * <li>原版 破裂动画在破裂时。</li>
 * <li> 滴液来自块方块的抢掠表，与NPC 的工具(财富，丝绸触摸，抢掠的修饰器)并进入背包。不匹配地面上的滴液。</li>
 * <li>该工具通过物品本身的{@code mineBlock}回调来获取耐久性。</li>
 * </ul>
 */
public class DigTask implements com.gaodynasty.gdynworld.internal.npc.ai.Node {

    private static final int STUCK_LIMIT = 100;

    private final DigOrder order;
    /** 屏蔽此 NPC 无法到达。留给他人。 */
    private final Set<BlockPos> unreachable = new HashSet<>();
    @Nullable
    private BlockPos current;
    private String phase = "";
    private float progress;
    private int lastStage = -1;
    private int stuckTicks;
    private double bestDistance = Double.MAX_VALUE;
    /** 走到方块旁边（普通移动子树，带清路）。 */
    private final com.gaodynasty.gdynworld.internal.npc.ai.Moves.Walker walker = new com.gaodynasty.gdynworld.internal.npc.ai.Moves.Walker(1.5);

    public DigTask(DigOrder order) {
        this.order = order;
    }

    public DigOrder order() {
        return order;
    }

    public WorkSite workSite() {
        return order;
    }

    @Override
    public void start(GdynNpc npc) {
        npc.setPathPolicy(com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.DIG_AND_BRIDGE); // 工人清理他们的道路
        order.join(npc);
    }

    @Override
    public Status tick(GdynNpc npc) {
        return step(npc) ? Status.SUCCESS : Status.RUNNING;
    }

    private boolean step(GdynNpc npc) {
        if (current == null || !order.wants(current)) {
            clearCurrent(npc, false);
            current = order.claim(npc.position(), unreachable);
            if (current == null) {
                if (!unreachable.isEmpty() && !order.isFinished()) {
                    npc.fail("fail.gdynworld.dig_unreachable", unreachable.size()); // 剩下的都够不着
                }
                return true; // 没有留下什么，这个NPC可以做
            }
        }
        Vec3 center = Vec3.atCenterOf(current);
        double distance = npc.getEyePosition().distanceTo(center);
        phase = distance > npc.blockReach() ? "phase.gdynworld.walking_to_block" : "phase.gdynworld.mining";
        if (distance > npc.blockReach()) {
            walkTowards(npc);
            return false;
        }

        walker.stop(npc);
        npc.getLookControl().setLookAt(center);
        ServerLevel level = order.level();
        BlockState state = level.getBlockState(current);
        progress += progressPerTick(npc, level, current, state);
        digEffects(npc, level, current, state);
        int stage = Math.min(9, (int) (progress * 10.0F));
        if (stage != lastStage) {
            level.destroyBlockProgress(npc.getId(), current, stage);
            lastStage = stage;
        }
        if (progress >= 1.0F) {
            breakBlock(npc, level, current, state);
            order.done(current);
            clearCurrent(npc, false);
        }
        return false;
    }

    private void walkTowards(GdynNpc npc) {
        double distance = npc.position().distanceTo(Vec3.atCenterOf(current));
        boolean clearing = npc.getNavigation() instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation nav
                && nav.currentAction() != null;
        if (clearing || distance < bestDistance - 0.25) { // 清理道路是取得进展的
            bestDistance = distance;
            stuckTicks = 0;
        } else if (++stuckTicks > STUCK_LIMIT) {
            unreachable.add(current);
            clearCurrent(npc, true);
            return;
        }
        walker.toward(npc, Vec3.atCenterOf(current));
    }

    private void clearCurrent(GdynNpc npc, boolean release) {
        if (current != null) {
            order.level().destroyBlockProgress(npc.getId(), current, -1);
            if (release) {
                order.release(current);
            }
        }
        current = null;
        progress = 0.0F;
        lastStage = -1;
        stuckTicks = 0;
        bestDistance = Double.MAX_VALUE;
    }

    /** 对于 NPC,与 {@code Player.getDigSpeed} / {@code getDestroyProgress}相同的公式。 */
    public static float progressPerTick(GdynNpc npc, ServerLevel level, BlockPos pos, BlockState state) {
        return DigSpeed.of(npc, false).perTick(level, pos, state);
    }

    /**
     * 挖掘速度里和方块无关的部分（工具、效率、急迫 / 挖掘疲劳、破坏速度、水下、离地），拍一次可以对很多方块算。
     * {@code copyTool} = 拷一份工具（给后台寻路用：拍完 NPC 换工具也不影响）。
     */
    public record DigSpeed(ItemStack tool, float efficiency, float multiplier) {
        public static DigSpeed of(GdynNpc npc, boolean copyTool) {
            ItemStack tool = copyTool ? npc.getMainHandItem().copy() : npc.getMainHandItem();
            float m = 1.0F;
            if (MobEffectUtil.hasDigSpeed(npc)) {
                m *= 1.0F + (MobEffectUtil.getDigSpeedAmplification(npc) + 1) * 0.2F;
            }
            if (npc.hasEffect(MobEffects.DIG_SLOWDOWN)) {
                m *= switch (npc.getEffect(MobEffects.DIG_SLOWDOWN).getAmplifier()) {
                    case 0 -> 0.3F;
                    case 1 -> 0.09F;
                    case 2 -> 0.0027F;
                    default -> 8.1E-4F;
                };
            }
            m *= (float) npc.getAttributeValue(Attributes.BLOCK_BREAK_SPEED);
            if (npc.isEyeInFluid(FluidTags.WATER)) {
                m *= (float) npc.getAttributeValue(Attributes.SUBMERGED_MINING_SPEED);
            }
            if (!npc.onGround()) {
                m /= 5.0F;
            }
            return new DigSpeed(tool, (float) npc.getAttributeValue(Attributes.MINING_EFFICIENCY), m);
        }

        public float perTick(net.minecraft.world.level.BlockGetter level, BlockPos pos, BlockState state) {
            float hardness = state.getDestroySpeed(level, pos);
            if (hardness < 0.0F) {
                return 0.0F;
            }
            if (hardness == 0.0F) {
                return 1.0F;
            }
            float speed = tool.getDestroySpeed(state);
            if (speed > 1.0F) {
                speed += efficiency;
            }
            speed *= multiplier;
            return speed / hardness / (canHarvest(tool, state) ? 30.0F : 100.0F);
        }
    }

    private static boolean canHarvest(ItemStack tool, BlockState state) {
        return !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
    }

    /**
     * 在挖掘时，像玩家一样：原版手臂摇摆和方块的撞击声每几滴(和原版客户端的开采声相同音量/投球)。
     */
    private static final net.minecraft.resources.ResourceLocation MINE = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/mine_right");

    public static void digEffects(GdynNpc npc, ServerLevel level, BlockPos pos, BlockState state) {
        // 挖掘动画（脚本注册的 gdynworld:npc/mine_right，只写用镐的手臂，腿照常走）
        com.gaodynasty.gdynworld.api.script.NpcAnimation.keep(npc, MINE, 20);
        if (!npc.swinging) {
            npc.swing(net.minecraft.world.InteractionHand.MAIN_HAND); // 一个完整的旋转，一个接一个
        }
        if (npc.tickCount % 4 == 0) {
            net.minecraft.world.level.block.SoundType sound = state.getSoundType(level, pos, npc);
            level.playSound(null, pos, sound.getHitSound(), net.minecraft.sounds.SoundSource.BLOCKS,
                    (sound.getVolume() + 1.0F) / 8.0F, sound.getPitch() * 0.5F);
        }
    }

    public static void breakBlock(GdynNpc npc, ServerLevel level, BlockPos pos, BlockState state) {
        ItemStack tool = npc.getMainHandItem();
        BlockEntity blockEntity = level.getBlockEntity(pos);
        boolean harvest = canHarvest(tool, state);
        List<ItemStack> drops = harvest ? Block.getDrops(state, level, pos, blockEntity, npc, tool) : List.of();

        // 原版删除：破碎粒子+声音，邻居更新，游戏事件。
        level.destroyBlock(pos, false, npc);
        if (harvest) {
            state.spawnAfterBreak(level, pos, tool, true); // e.g.矿产经验
            for (ItemStack drop : drops) {
                ItemStack rest = npc.storeLoot(drop);
                if (!rest.isEmpty()) {
                    Block.popResource(level, pos, rest);
                }
            }
        }
        if (!tool.isEmpty()) {
            for (int i = npc.scaledWear(1); i > 0 && !tool.isEmpty(); i--) {
                tool.getItem().mineBlock(tool, level, state, pos, npc); // 原版耐用性回调，按磨损倍率调几次
            }
        }
    }

    @Override
    public void stop(GdynNpc npc) {
        clearCurrent(npc, true);
        walker.stop(npc);
        order.leave(npc);
    }

    @Override
    public void resumed(GdynNpc npc) {
        walker.resumed(npc);
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.DIGGING;
    }

    @Override
    public String phase() {
        return phase;
    }

    @Override
    @Nullable
    public BlockPos displayTarget() {
        return current;
    }
}
