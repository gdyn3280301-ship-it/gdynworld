package creation.tools;

import com.gaodynasty.gdynworld.api.physics.AirRoom;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.physics.Magnets;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Wing;
import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import core.electric.ElectricGrid;
import creation.energy.Energy;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 万能工程表行为脚本（挂载在真物品 {@code lordera_creation:engineering_meter} 上，不占动态槽位，支持热重载）。
 * <ul>
 *   <li><b>右键</b>：切换实时 3D 工程视野模式（关闭 → 热成像红灰蓝 → 电力/能源 → 磁场矢量 → 气室/力学）；</li>
 *   <li><b>潜行 + 右键方块</b>：读取该格全维度精确数值（电气 / 能源 / 温度 / 磁场 / 气室 / 刚体）。</li>
 * </ul>
 */
public final class EngineeringMeterScript extends ItemScript {
    @Override
    public String id() {
        return "lordera_creation:engineering_meter";
    }

    @Before("use")
    public InteractionResult toggleVision(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
        if (!(level instanceof ServerLevel) || !(user instanceof ServerPlayer player)) return InteractionResult.PASS;
        EngineeringVision.cycleMode(player);
        return InteractionResult.SUCCESS;
    }

    @Before("useOn")
    public InteractionResult inspectOrToggle(UseOnContext ctx) {
        if (!(ctx.getPlayer() instanceof ServerPlayer player)) return InteractionResult.PASS;
        if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.PASS;

        // 普通右键：切换实时 3D 视野模式；潜行右键方块：精密单点读数
        if (!player.isShiftKeyDown()) {
            EngineeringVision.cycleMode(player);
            return InteractionResult.SUCCESS;
        }

        BlockPos pos = ctx.getClickedPos();
        BlockState state = level.getBlockState(pos);
        Vec3 realPos = BlockPiece.real(level, pos);
        ServerLevel realLevel = (ServerLevel) BlockPiece.realLevel(level);
        BlockPiece piece = BlockPiece.of(level, pos);
        RigidBody body = piece != null ? piece.body() : null;

        player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.header",
                state.getBlock().getName()));

        ElectricGrid.Reading elec = ElectricGrid.reading(level, pos);
        if (elec != null && (Math.abs(elec.voltage) > 0.01 || Math.abs(elec.current) > 0.001 || !elec.role.isEmpty())) {
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.electric",
                    elec.voltage, elec.current, elec.power, elec.resistance));
        }

        Energy.Store store = Energy.storeAt(level, pos);
        if (store == null && body != null) store = Energy.storeOn(body);
        if (store != null) {
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.energy",
                    store.type().id(), store.stored(), store.capacity(), store.ratio() * 100.0));
        }

        double temp = Heat.get(level, pos);
        player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.heat", temp));

        double bMag = Magnets.at(realLevel, realPos).length();
        if (bMag > 0.005) {
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.magnet", bMag * 1000.0));
        }

        AirRoom room = findRoom(body, realPos);
        if (room != null) {
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.air_room",
                    room.pressure() * 101.325, room.oxygen() * 100.0, room.volume()));
        } else {
            double rho = Wing.air(realLevel, realPos.y);
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.air_open",
                    rho, (int) Math.floor(realPos.y)));
        }

        if (body != null) {
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.body",
                    body.mass(), body.velocity().length(), body.spin().length()));
        }

        realLevel.playSound(null, realPos.x, realPos.y, realPos.z,
                SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.45F, 1.55F);
        realLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                realPos.x, realPos.y + 0.55, realPos.z, 3, 0.12, 0.12, 0.12, 0.01);

        return InteractionResult.SUCCESS;
    }

    @After("tooltip")
    public void addTooltip(ItemStack stack, List<Component> lines) {
        lines.add(Component.translatable("item.lordera_creation.engineering_meter.tip_use").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.lordera_creation.engineering_meter.tip_sneak").withStyle(ChatFormatting.DARK_GRAY));
    }

    private static AirRoom findRoom(RigidBody body, Vec3 worldPos) {
        if (body == null) return null;
        for (AirRoom r : body.rooms()) {
            if (r.contains(worldPos)) return r;
        }
        for (AirRoom r : body.rooms()) {
            if (r.capacity() > 0) return r;
        }
        return null;
    }
}
