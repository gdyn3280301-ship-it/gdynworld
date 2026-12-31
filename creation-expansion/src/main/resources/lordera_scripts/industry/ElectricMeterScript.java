package creation.industry;

import core.kit.Ids;
import core.kit.BlockFx;
import core.kit.BlockStore;
import core.kit.States;

import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import core.electric.ElectricGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;


/**
 * Create 风格工业电表运行时（{@code lordera_creation:electric_meter}）：
 * 超低内阻（0.005 Ω）串联进任意电路，实时采集电压、电流、瞬时功率并累计总耗电量（kJ），
 * 自动同步给客户端护目镜悬停 HUD；潜行右键清零累计电量。
 */
@Script(defaultOn = true)
public final class ElectricMeterScript extends RuleScript {
    public static final ResourceLocation METER_ID = ResourceLocation.parse("lordera_creation:electric_meter");
    private final MachineTelemetry readings = new MachineTelemetry("lordera_creation:meter_reading",4);
    private static final class Counter { double kj; }
    private static final BlockStore<Counter> ENERGY_KJ = new BlockStore<>(
            state -> !state.isAir() && state.is(Ids.block(METER_ID)), Counter::new);

    public static final String[] MODE_LABELS = {"电流表 (A · 串联)", "电压表 (V · 并联)", "欧姆表 (Ω · 断电测阻)"};

    @Override
    public void onAttach(MinecraftServer server) {
        ElectricGrid.bindBlock(METER_ID.toString(), Ids.block(METER_ID), ElectricGrid.Role.METER, 0.005,
                st -> States.intProp(st, "mode", 0) % 3);
    }

    @Override
    public void onDetach(MinecraftServer server) {
        readings.close();
        ENERGY_KJ.clear();
    }

    public static void track(ServerLevel level, BlockPos pos) {
        ElectricGrid.register(level, pos);
        ENERGY_KJ.getOrCreate(level, pos);
    }

    public static double energyOf(ServerLevel level, BlockPos pos) {
        Counter counter = ENERGY_KJ.get(level, pos);
        return counter == null ? 0.0 : counter.kj;
    }

    public static void resetEnergy(ServerLevel level, BlockPos pos) {
        ENERGY_KJ.getOrCreate(level, pos).kj = 0;
    }

    // MachineIndex discovers meters on chunk load and block changes.
    @Update(interval = 4)
    public void tickMeters(MinecraftServer server) {
        ENERGY_KJ.forEachLoaded((level, pos, state, counter) -> {
            ElectricGrid.Reading r = ElectricGrid.readingOrNull(level, pos);
            int mode = States.intProp(state, "mode", 0) % 3;
            double v = r == null ? 0 : r.voltage;
            double a = r == null ? 0 : r.current;
            double w = watts(r);
            if (mode == 0) counter.kj += w * 0.2 / 1000.0;
            double col3 = mode == 2 ? (r == null ? -1.0 : r.resistance) : counter.kj;
            States.setLit(level, pos, state, Math.abs(v) > 0.5 || Math.abs(a) > 0.05 || (mode == 2 && col3 >= 0));
            if (r == null) readings.remove(level, pos);
            else readings.publish(level, pos, v, a, w, col3);
        }, readings::remove);
    }

    private static double watts(ElectricGrid.Reading r) {
        if (r == null) return 0;
        double power = Math.abs(r.power);
        return power < 0.01 && Math.abs(r.current) > 0.001 && Math.abs(r.voltage) > 0.01
                ? Math.abs(r.voltage * r.current) : power;
    }

    public static final class BlockHook extends BlockScript {
        @Override public String id() { return METER_ID.toString(); }

        @Before("place")
        public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moved) {
            if (level instanceof ServerLevel sl) track(sl, pos);
        }

        @Before("use")
        public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (level.isClientSide() || !(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
                return InteractionResult.SUCCESS;
            }
            track(sl, pos);
            if (sp.isShiftKeyDown()) {
                resetEnergy(sl, pos);
                BlockFx.sound(sl, pos, SoundEvents.UI_BUTTON_CLICK.value(), 0.5F, 1.3F);
                sp.displayClientMessage(Component.literal("§e[电力万用表] §f累计电量已清零（0.00 kJ）"), true);
                return InteractionResult.SUCCESS;
            }
            int next = (States.intProp(state, "mode", 0) + 1) % 3;
            var mp = States.findInt(state, "mode");
            if (mp != null) sl.setBlock(pos, state.setValue(mp, next), net.minecraft.world.level.block.Block.UPDATE_ALL);
            BlockFx.sound(sl, pos, SoundEvents.UI_BUTTON_CLICK.value(), 0.6F, 1.0F + next * 0.2F);
            sp.displayClientMessage(Component.literal("§6[电力万用表] §f已切换档位：§b" + MODE_LABELS[next]), true);
            return InteractionResult.SUCCESS;
        }
    }
}
