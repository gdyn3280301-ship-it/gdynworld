package creation.tools;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 黄铜工程师扳手行为脚本（挂载在真物品 {@code lordera_creation:brass_wrench} 上，零动态槽占用，支持热重载）。
 * <ul>
 *   <li><b>右键方块</b>：丝滑旋转 6 向 / 水平朝向 / 轴向，或循环切换脚本方块的 {@code stage} 工作档位；</li>
 *   <li><b>潜行 + 右键</b>：无损拆卸机械、红石、玻璃、金属或脚本方块并直接收入背包。</li>
 * </ul>
 */
public final class BrassWrenchScript extends ItemScript {
    @Override
    public String id() {
        return "lordera_creation:brass_wrench";
    }

    @Before("useOn")
    public InteractionResult onWrench(UseOnContext ctx) {
        if (!(ctx.getPlayer() instanceof ServerPlayer player)) return InteractionResult.PASS;
        if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.PASS;

        BlockPos pos = ctx.getClickedPos();
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0) return InteractionResult.PASS;

        Vec3 realPos = BlockPiece.real(level, pos);
        ServerLevel realLevel = (ServerLevel) BlockPiece.realLevel(level);

        // 潜行右键：无损拆收工程方块
        if (player.isShiftKeyDown()) {
            ItemStack drop = new ItemStack(state.getBlock().asItem());
            if (drop.isEmpty()) return InteractionResult.PASS;
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            if (!player.isCreative() && !player.getInventory().add(drop)) {
                player.drop(drop, false);
            }
            realLevel.playSound(null, realPos.x, realPos.y, realPos.z,
                    SoundEvents.COPPER_BREAK, SoundSource.PLAYERS, 0.65F, 1.35F);
            realLevel.sendParticles(ParticleTypes.CRIT,
                    realPos.x, realPos.y + 0.5, realPos.z, 6, 0.25, 0.25, 0.25, 0.04);
            player.displayClientMessage(Component.translatable("message.lordera_creation.wrench.dismantled",
                    state.getBlock().getName()), true);
            return InteractionResult.SUCCESS;
        }

        // 普通右键：优先旋转朝向 / 轴向
        BlockState next = rotateState(state, ctx.getClickedFace());
        if (next != state) {
            level.setBlock(pos, next, Block.UPDATE_ALL);
            realLevel.playSound(null, realPos.x, realPos.y, realPos.z,
                    SoundEvents.COPPER_PLACE, SoundSource.PLAYERS, 0.55F, 1.45F);
            realLevel.sendParticles(ParticleTypes.WAX_ON,
                    realPos.x, realPos.y + 0.5, realPos.z, 4, 0.22, 0.22, 0.22, 0.02);
            player.displayClientMessage(Component.translatable("message.lordera_creation.wrench.rotated",
                    state.getBlock().getName()), true);
            return InteractionResult.SUCCESS;
        }

        // 若无朝向属性且是脚本方块（带 stage），则循环切换档位
        if (state.hasProperty(com.gaodynasty.gdynworld.internal.slot.content.SlotBlock.STAGE)) {
            int cur = ScriptBlock.stageOf(state);
            int nxt = (cur + 1) % 4;
            ScriptBlock.setStage(level, pos, nxt);
            realLevel.playSound(null, realPos.x, realPos.y, realPos.z,
                    SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.55F, 1.25F + nxt * 0.1F);
            player.displayClientMessage(Component.translatable("message.lordera_creation.wrench.stage", nxt), true);
            return InteractionResult.SUCCESS;
        }

        return InteractionResult.PASS;
    }

    private static BlockState rotateState(BlockState state, Direction clickedFace) {
        if (state.hasProperty(BlockStateProperties.FACING)) {
            Direction cur = state.getValue(BlockStateProperties.FACING);
            Direction[] order = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.UP, Direction.DOWN};
            int idx = 0;
            for (int i = 0; i < order.length; i++) if (order[i] == cur) { idx = i; break; }
            return state.setValue(BlockStateProperties.FACING, order[(idx + 1) % order.length]);
        }
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            return state.rotate(Rotation.CLOCKWISE_90);
        }
        if (state.hasProperty(BlockStateProperties.AXIS)) {
            Direction.Axis cur = state.getValue(BlockStateProperties.AXIS);
            Direction.Axis nxt = switch (cur) {
                case X -> Direction.Axis.Y;
                case Y -> Direction.Axis.Z;
                case Z -> Direction.Axis.X;
            };
            return state.setValue(BlockStateProperties.AXIS, nxt);
        }
        BlockState rotated = state.rotate(Rotation.CLOCKWISE_90);
        return rotated != state ? rotated : state;
    }

    @After("tooltip")
    public void addTooltip(ItemStack stack, List<Component> lines) {
        lines.add(Component.translatable("item.lordera_creation.brass_wrench.tip_use").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.lordera_creation.brass_wrench.tip_sneak").withStyle(ChatFormatting.DARK_GRAY));
    }
}
