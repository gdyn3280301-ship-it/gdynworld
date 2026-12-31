package creation.industry;

import com.gaodynasty.gdynworld.api.script.BlockPorts;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import core.electric.ElectricGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 手持铜导线卷轴（{@code lordera_creation:copper_wire_spool}）：
 * <ul>
 *   <li>支持<b>跨层级拉线</b>：普通世界 ↔ 普通世界、普通世界 ↔ 物理船体/载具、物理刚体 A ↔ 物理刚体 B（含父子关节结构）；</li>
 *   <li>右键第 1 次选定导电设备起点，右键第 2 次直接拉出悬空 3D 软体导线；</li>
 *   <li>潜行 + 右键导电设备：一键剪断该格上所有悬空导线。</li>
 * </ul>
 */
public final class CopperWireSpoolScript extends ItemScript {
    private static final double MAX_CABLE_LENGTH = 32.0;
    private record Pending(ServerLevel level, BlockPos pos, int pole) {}
    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();

    @Override
    public String id() {
        return "lordera_creation:copper_wire_spool";
    }

    /** 根据玩家准星点击位置和设备朝向，识别点中了红色正极(+1)还是蓝色负极(-1)。 */
    private static int detectPole(BlockState st, BlockPos pos, Vec3 hit) {
        return switch (BlockPorts.nearest(st,pos,hit,"+","-")) {
            case "+" -> 1;
            case "-" -> -1;
            default -> 0;
        };
    }

    private static String poleLabel(int pole) {
        return pole > 0 ? "§c正极(+)§r" : (pole < 0 ? "§9负极(-)§r" : "中心");
    }

    @Before("useOn")
    public InteractionResult onUseOn(UseOnContext ctx) {
        if (!(ctx.getPlayer() instanceof ServerPlayer sp)) return InteractionResult.PASS;
        if (!(ctx.getLevel() instanceof ServerLevel sl)) return InteractionResult.PASS;

        BlockPos pos = ctx.getClickedPos().immutable();
        BlockState st = sl.getBlockState(pos);

        // 潜行右键：剪断该设备所有悬空导线并取消手中的待连线预览
        if (sp.isShiftKeyDown()) {
            PENDING.remove(sp.getUUID());
            ElectricGrid.syncPending(sp, null, null, 0);
            int cut = ElectricGrid.disconnectAll(sl, pos);
            sl.playSound(null, pos, SoundEvents.SHEEP_SHEAR, SoundSource.PLAYERS, 0.7F, 1.2F);
            sp.displayClientMessage(Component.translatable("message.lordera_creation.spool.disconnected", cut), true);
            return InteractionResult.SUCCESS;
        }

        // 检查目标方块是否导电（兼容所有原版金属块 + 电气机器 + 铜缆）
        if (ElectricGrid.blockResistance(st) < 0) {
            sp.displayClientMessage(Component.translatable("message.lordera_creation.spool.not_conductive"), true);
            return InteractionResult.SUCCESS;
        }

        // 确保被连线端已注册进 ElectricGrid 与 ElectricRuntime
        ElectricRuntime.track(sl, pos);
        int pole = detectPole(st, pos, ctx.getClickLocation());

        Pending first = PENDING.get(sp.getUUID());
        if (first == null || (first.level == sl && first.pos.equals(pos))) {
            PENDING.put(sp.getUUID(), new Pending(sl, pos, pole));
            ElectricGrid.syncPending(sp, sl, pos, pole);
            Vec3 real = BlockPiece.real(sl, pos);
            ((ServerLevel) BlockPiece.realLevel(sl)).playSound(null, real.x, real.y, real.z,
                    SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.6F, pole > 0 ? 1.4F : 1.1F);
            sp.displayClientMessage(Component.literal("⚡ 已选中起点 " + poleLabel(pole)
                    + " (" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")"), true);
            return InteractionResult.SUCCESS;
        }

        PENDING.remove(sp.getUUID());
        ElectricGrid.syncPending(sp, null, null, 0);
        // 统一换算到真实世界坐标计算跨层级距离（支持 世界 ↔ 船体 ↔ 子刚体）
        if (BlockPiece.realLevel(first.level) != BlockPiece.realLevel(sl)) {
            sp.displayClientMessage(Component.translatable("message.lordera_creation.spool.too_far"), true);
            return InteractionResult.SUCCESS;
        }

        Vec3 worldA = BlockPiece.real(first.level, first.pos);
        Vec3 worldB = BlockPiece.real(sl, pos);
        double dist = worldA.distanceTo(worldB);
        if (dist > MAX_CABLE_LENGTH) {
            sp.displayClientMessage(Component.translatable("message.lordera_creation.spool.too_far"), true);
            return InteractionResult.SUCCESS;
        }

        ElectricGrid.Cable cable = ElectricGrid.connect(first.level, first.pos, first.pole, sl, pos, pole, 0.04);
        ServerLevel realLevel = (ServerLevel) BlockPiece.realLevel(sl);
        realLevel.playSound(null, worldB.x, worldB.y, worldB.z,
                SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6F, 1.4F);
        if (cable != null) {
            sp.displayClientMessage(Component.literal(String.format("⚡ 已连接 %s → %s (%.1fm, %.2fΩ)",
                    poleLabel(first.pole), poleLabel(pole), cable.length(), cable.resistance())), true);
        } else {
            sp.displayClientMessage(Component.literal("⚡ 该对端子已存在导线连接"), true);
        }
        return InteractionResult.SUCCESS;
    }
}
