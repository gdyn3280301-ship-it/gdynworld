package creation.physics;

import com.gaodynasty.gdynworld.api.physics.AirRoom;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.physics.Magnets;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import core.electric.ElectricGrid;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 电力系统手持工具（归属创造附属，读取主模组 {@link ElectricGrid} 底座数据）：
 * <ul>
 *   <li>{@link Multimeter}：万能电表 + 环境综合检测仪（读电压 V、电流 A、功率 W、温度 °C、磁场、气压/含氧）。</li>
 *   <li>{@link CableSpool}：软体导线卷（两点拉真实电阻导线，支持跨空/跨船连接；潜行右键拆线）。</li>
 * </ul>
 */
public final class ElectricTools {
    private ElectricTools() {}

    /** 万能电表 & 环境检测仪。 */
    public static final class Multimeter extends ItemScript {
        @Override public String id() {
            return ElectricBlocks.NS + "multimeter";
        }

        @Override public void configure(ScriptItem def) {
            def.texture("minecraft:item/compass").stackSize(1);
        }

        @Override public InteractionResult onUseOn(UseOnContext ctx) {
            if (!(ctx.getPlayer() instanceof ServerPlayer player)) return InteractionResult.PASS;
            if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.PASS;
            BlockPos pos = ctx.getClickedPos();
            ElectricGrid.Reading r = ElectricGrid.reading(level, pos);
            double temp = Heat.get(level, pos);
            Vec3 wp = BlockPiece.real(level, pos);
            double bMag = Magnets.at((ServerLevel) BlockPiece.realLevel(level), wp).length();
            AirRoom room = findRoom(level, pos);

            if (room != null) {
                player.displayClientMessage(Component.translatable("message.lordera_creation.electric.meter_full",
                        String.format("%.1f", r.voltage),
                        String.format("%.2f", r.current),
                        String.format("%.1f", r.power),
                        String.format("%.1f", temp),
                        String.format("%.2f", bMag),
                        String.format("%.2f", room.pressure()),
                        Math.round(room.oxygen() * 100)), true);
            } else {
                player.displayClientMessage(Component.translatable("message.lordera_creation.electric.meter",
                        String.format("%.1f", r.voltage),
                        String.format("%.2f", r.current),
                        String.format("%.1f", r.power),
                        String.format("%.1f", temp),
                        String.format("%.2f", bMag)), true);
            }
            return InteractionResult.SUCCESS;
        }

        @Override public void tooltip(ItemStack stack, List<Component> lines) {
            lines.add(Component.translatable("item.lordera_creation.multimeter.tip").withStyle(ChatFormatting.GRAY));
        }

        private static AirRoom findRoom(ServerLevel level, BlockPos pos) {
            BlockPiece piece = BlockPiece.of(level, pos);
            if (piece == null) return null;
            for (AirRoom r : piece.body().rooms()) return r;
            return null;
        }
    }

    /** 软体导线卷：右键两点拉一条带真实长度电阻的导线（支持跨船体），潜行右键拆除该格所有导线。 */
    public static final class CableSpool extends ItemScript {
        private record Anchor(ServerLevel level, BlockPos pos) {}

        private final Map<UUID, Anchor> pending = new HashMap<>();

        @Override public String id() {
            return ElectricBlocks.NS + "cable_spool";
        }

        @Override public void configure(ScriptItem def) {
            def.texture("minecraft:item/lead").stackSize(1);
        }

        @Override public InteractionResult onUseOn(UseOnContext ctx) {
            if (!(ctx.getPlayer() instanceof ServerPlayer player)) return InteractionResult.PASS;
            if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.PASS;
            BlockPos pos = ctx.getClickedPos().immutable();

            if (player.isShiftKeyDown()) {
                pending.remove(player.getUUID());
                int n = ElectricGrid.disconnectAll(level, pos);
                player.displayClientMessage(Component.translatable("message.lordera_creation.electric.cable_clear", n), true);
                return InteractionResult.SUCCESS;
            }

            if (ElectricGrid.blockResistance(level.getBlockState(pos)) < 0) {
                player.displayClientMessage(Component.translatable("message.lordera_creation.electric.not_conductor"), true);
                return InteractionResult.FAIL;
            }

            Anchor first = pending.get(player.getUUID());
            if (first == null) {
                pending.put(player.getUUID(), new Anchor(level, pos));
                player.displayClientMessage(Component.translatable("message.lordera_creation.electric.cable_start"), true);
                level.playSound(null, pos, SoundEvents.LEASH_KNOT_PLACE, SoundSource.BLOCKS, 0.5F, 1.2F);
                return InteractionResult.SUCCESS;
            }

            pending.remove(player.getUUID());
            if (first.level == level && first.pos.equals(pos)) {
                player.displayClientMessage(Component.translatable("message.lordera_creation.electric.cable_cancel"), true);
                return InteractionResult.SUCCESS;
            }
            ElectricGrid.Cable cable = ElectricGrid.connect(first.level, first.pos, level, pos, 0.08);
            if (cable == null) {
                player.displayClientMessage(Component.translatable("message.lordera_creation.electric.cable_exists"), true);
                return InteractionResult.FAIL;
            }
            player.displayClientMessage(Component.translatable("message.lordera_creation.electric.cable_done",
                    String.format("%.1f", cable.length()), String.format("%.2f", cable.resistance())), true);
            level.playSound(null, pos, SoundEvents.LEASH_KNOT_PLACE, SoundSource.BLOCKS, 0.6F, 1.5F);
            return InteractionResult.SUCCESS;
        }

        @Override public void tooltip(ItemStack stack, List<Component> lines) {
            lines.add(Component.translatable("item.lordera_creation.cable_spool.tip").withStyle(ChatFormatting.GRAY));
        }
    }
}
