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
 * <p>
 * 右键任意静态方块或物理船体方块，综合读取该处的电气（{@link ElectricGrid}）、通用能源（{@link Energy}）、
 * 热力（{@link Heat}）、磁场（{@link Magnets}）、气室/大气（{@link AirRoom} / {@link Wing}）与物理刚体运动状态。
 */
public final class EngineeringMeterScript extends ItemScript {
    @Override
    public String id() {
        return "lordera_creation:engineering_meter";
    }

    @Before("useOn")
    public InteractionResult inspectBlock(UseOnContext ctx) {
        if (!(ctx.getPlayer() instanceof ServerPlayer player)) return InteractionResult.PASS;
        if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.PASS;

        BlockPos pos = ctx.getClickedPos();
        BlockState state = level.getBlockState(pos);
        Vec3 realPos = BlockPiece.real(level, pos);
        ServerLevel realLevel = (ServerLevel) BlockPiece.realLevel(level);
        BlockPiece piece = BlockPiece.of(level, pos);
        RigidBody body = piece != null ? piece.body() : null;

        // 标题行
        player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.header",
                state.getBlock().getName()));

        // 1. 电气读数（仅在有电压、电流、功率或角色时显示）
        ElectricGrid.Reading elec = ElectricGrid.reading(level, pos);
        if (elec != null && (Math.abs(elec.voltage) > 0.01 || Math.abs(elec.current) > 0.001 || !elec.role.isEmpty())) {
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.electric",
                    elec.voltage, elec.current, elec.power, elec.resistance));
        }

        // 2. 通用能源标准读数（优先查方块位置，再查所在物理刚体）
        Energy.Store store = Energy.storeAt(level, pos);
        if (store == null && body != null) store = Energy.storeOn(body);
        if (store != null) {
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.energy",
                    store.type().id(), store.stored(), store.capacity(), store.ratio() * 100.0));
        }

        // 3. 热力温度
        double temp = Heat.get(level, pos);
        player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.heat", temp));

        // 4. 磁场强度（有磁场时显示）
        double bMag = Magnets.at(realLevel, realPos).length();
        if (bMag > 0.005) {
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.magnet", bMag * 1000.0));
        }

        // 5. 气室 / 大气密度
        AirRoom room = findRoom(body, realPos);
        if (room != null) {
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.air_room",
                    room.pressure() * 101.325, room.oxygen() * 100.0, room.volume()));
        } else {
            double rho = Wing.air(realLevel, realPos.y);
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.air_open",
                    rho, (int) Math.floor(realPos.y)));
        }

        // 6. 物理刚体运动状态
        if (body != null) {
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.body",
                    body.mass(), body.velocity().length(), body.spin().length()));
        }

        // 声效与探针粒子反馈
        realLevel.playSound(null, realPos.x, realPos.y, realPos.z,
                SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.45F, 1.55F);
        realLevel.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                realPos.x, realPos.y + 0.55, realPos.z, 3, 0.12, 0.12, 0.12, 0.01);

        return InteractionResult.SUCCESS;
    }

    @Before("use")
    public InteractionResult inspectAmbient(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
        if (!(level instanceof ServerLevel sl) || !(user instanceof ServerPlayer player)) return InteractionResult.PASS;
        if (!player.isShiftKeyDown()) return InteractionResult.PASS;

        Vec3 p = player.position();
        double rho = Wing.air(sl, p.y);
        double bMag = Magnets.at(sl, p).length();
        player.displayClientMessage(Component.translatable("message.lordera_creation.meter.air_open",
                rho, (int) Math.floor(p.y)), true);
        if (bMag > 0.005) {
            player.sendSystemMessage(Component.translatable("message.lordera_creation.meter.magnet", bMag * 1000.0));
        }
        sl.playSound(null, p.x, p.y, p.z, SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.4F, 1.7F);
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
