package creation.survival;

import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 玩家体温与环境冷热影响脚本壳子（{@code creation.survival.PlayerTemperatureScript}）。
 * <p>
 * 接入核心 {@link Heat} 真实方块温度场、维度（下界高温 / 末地低温）、群系气候、昼夜温差、海拔、涉水淋雨与护甲隔热，
 * 并在极端低温/高温时触发失温冻伤或中暑减益。默认关闭，可在脚本管理界面一键开关与调参；
 * 同时对外暴露 {@link #bodyTemp} / {@link #ambientTemp} / {@link #addTempOffset} 供工业附属（隔热服、空调、冷饮等）扩展。
 */
@Script(defaultOn = false)
public final class PlayerTemperatureScript extends RuleScript {
    static final Param<Double> RATE = Param.decimal("rate", 1.0)
            .range(0.1, 4.0).step(0.1)
            .label("param.lordera_creation.temp.rate");
    static final Param<Boolean> DAMAGE = Param.bool("damage", true)
            .label("param.lordera_creation.temp.damage");
    static final Param<Boolean> BYPASS_CREATIVE = Param.bool("bypass_creative", true)
            .label("param.lordera_creation.temp.bypass_creative");
    static final Param<Boolean> SHOW_HUD = Param.bool("show_hud", true)
            .label("param.lordera_creation.temp.show_hud");

    public static final double NORMAL_BODY_C = 37.0;
    public static final double COMFORT_MIN_C = 10.0;
    public static final double COMFORT_MAX_C = 34.0;

    private static final class TempState {
        double bodyC = NORMAL_BODY_C;
        double ambientC = 22.0;
        double externalOffsetC = 0.0;
    }

    private static final Map<UUID, TempState> STATES = new ConcurrentHashMap<>();

    @Override
    public void onDetach(MinecraftServer server) {
        STATES.clear();
    }

    /** 公共只读接口：获取玩家当前核心体温（°C，正常 37.0°C）。 */
    public static double bodyTemp(ServerPlayer player) {
        TempState st = STATES.get(player.getUUID());
        return st != null ? st.bodyC : NORMAL_BODY_C;
    }

    /** 公共只读接口：获取玩家当前体感环境温度（°C）。 */
    public static double ambientTemp(ServerPlayer player) {
        TempState st = STATES.get(player.getUUID());
        return st != null ? st.ambientC : 22.0;
    }

    /** 公共扩展接口：供其他脚本（热饮、冰水、隔热服、暖气等）给玩家注入瞬时或持续温度补偿。 */
    public static void addTempOffset(ServerPlayer player, double deltaC) {
        TempState st = STATES.computeIfAbsent(player.getUUID(), k -> new TempState());
        st.externalOffsetC = Math.clamp(st.externalOffsetC + deltaC, -40.0, 40.0);
    }

    @Update(interval = 10)
    public void tickTemperature(MinecraftServer server) {
        double rate = RATE.get(this);
        boolean dealDamage = DAMAGE.get(this);
        boolean bypassCreative = BYPASS_CREATIVE.get(this);
        boolean showHud = SHOW_HUD.get(this);

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.isAlive()) {
                STATES.remove(player.getUUID());
                continue;
            }
            TempState st = STATES.computeIfAbsent(player.getUUID(), k -> new TempState());
            if (player.isSpectator() || (bypassCreative && player.isCreative())) {
                st.bodyC = NORMAL_BODY_C;
                st.externalOffsetC = 0.0;
                continue;
            }

            double ambient = sampleAmbientCelsius(player) + st.externalOffsetC;
            st.ambientC = ambient;
            // 外部补偿随时间自然衰减
            st.externalOffsetC *= 0.85;
            if (Math.abs(st.externalOffsetC) < 0.05) st.externalOffsetC = 0.0;

            // 计算目标体温：在舒适区间 [10°C, 34°C] 内恒定回正至 37.0°C；超出舒适区按温差缓慢失温/中暑
            double targetBody = NORMAL_BODY_C;
            if (ambient < COMFORT_MIN_C) {
                double coldExcess = COMFORT_MIN_C - ambient;
                targetBody = NORMAL_BODY_C - Math.min(5.0, coldExcess * 0.095);
            } else if (ambient > COMFORT_MAX_C) {
                double heatExcess = ambient - COMFORT_MAX_C;
                targetBody = NORMAL_BODY_C + Math.min(5.5, heatExcess * 0.085);
            }

            // 抗火药水大幅缓解高温中暑
            if (targetBody > NORMAL_BODY_C && player.hasEffect(MobEffects.FIRE_RESISTANCE)) {
                targetBody = NORMAL_BODY_C + (targetBody - NORMAL_BODY_C) * 0.25;
            }

            // 平滑积分核心体温（每 0.5 秒步进）
            double step = 0.025 * rate;
            st.bodyC += (targetBody - st.bodyC) * Math.min(0.5, step);

            applyThermalEffects(player, st, dealDamage, showHud);
        }
    }

    /** 采样玩家所处位置的综合体感环境温度（°C）：维度 + 群系 + 昼夜 + 海拔 + 核心 Heat 方块热源 + 涉水 + 护甲。 */
    protected double sampleAmbientCelsius(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        BlockPos pos = player.blockPosition();

        // 1. 维度基准温度
        double temp;
        if (level.dimension() == Level.NETHER) {
            temp = 82.0;
        } else if (level.dimension() == Level.END) {
            temp = 4.0;
        } else {
            Biome biome = level.getBiome(pos).value();
            // 原版群系温度约 -0.7(冰原) ~ 2.0(沙漠) → 映射到 -15°C ~ 42°C
            temp = 8.0 + biome.getBaseTemperature() * 17.0;

            // 昼夜温差（夜间降温，沙漠温差更大）
            long dayTime = level.getDayTime() % 24000L;
            boolean isNight = dayTime >= 13000L && dayTime <= 23000L;
            if (isNight) {
                temp -= (biome.getBaseTemperature() >= 1.5F) ? 18.0 : 9.0;
            }

            // 海拔降温（高于 Y=96 每升高 16 格约降 2.5°C）
            if (pos.getY() > 96) {
                temp -= (pos.getY() - 96) * 0.15;
            }
        }

        // 2. 涉水 / 淋雨降温
        if (player.isInWaterOrRain()) {
            temp -= player.isInWater() ? 14.0 : 6.0;
        }
        if (player.isOnFire()) {
            temp += 45.0;
        }

        // 3. 采样核心 Heat 附近 3x3x3 方块真实热场（熔炉/锅炉/营火/岩浆都会辐射热量）
        double maxHeatDiff = 0.0;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    mp.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                    double blockC = Heat.get(level, mp);
                    if (blockC > 30.0) {
                        double dist = Math.max(1.0, Math.sqrt(dx * dx + dy * dy + dz * dz));
                        double contrib = (blockC - 25.0) / (dist * 3.5);
                        if (contrib > maxHeatDiff) maxHeatDiff = contrib;
                    }
                }
            }
        }
        temp += Math.min(60.0, maxHeatDiff);

        // 4. 护甲基础隔热修正（皮革保暖，酷热下穿全套金属甲闷热）
        double insulation = 0.0;
        int metalPieces = 0;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack stack = player.getItemBySlot(slot);
            if (stack.getItem() instanceof ArmorItem armor) {
                if (armor.getMaterial().is(ArmorMaterials.LEATHER)) insulation += 4.5;
                else metalPieces++;
            }
        }
        if (temp < COMFORT_MIN_C) temp += insulation;
        if (temp > COMFORT_MAX_C) temp += metalPieces * 2.0;

        return temp;
    }

    private static void applyThermalEffects(ServerPlayer player, TempState st, boolean dealDamage, boolean showHud) {
        double body = st.bodyC;
        if (body < 35.2) {
            // 失温：冻僵减速 + 严重时冻伤扣血
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, body < 33.8 ? 1 : 0, true, false, true));
            player.setTicksFrozen(Math.min(player.getTicksRequiredToFreeze() + 40, player.getTicksFrozen() + 25));
            if (dealDamage && body < 33.8) {
                player.hurt(player.damageSources().freeze(), 1.0F);
            }
            if (showHud) {
                player.displayClientMessage(Component.translatable("message.lordera_creation.temp.cold",
                        String.format("%.1f", body), String.format("%.0f", st.ambientC)), true);
            }
        } else if (body > 38.8) {
            // 中暑：虚弱/饥饿 + 严重时热射病扣血
            player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 40, 0, true, false, true));
            player.addEffect(new MobEffectInstance(MobEffects.HUNGER, 40, body > 40.2 ? 1 : 0, true, false, true));
            if (dealDamage && body > 40.2) {
                player.hurt(player.damageSources().onFire(), 1.0F);
            }
            if (showHud) {
                player.displayClientMessage(Component.translatable("message.lordera_creation.temp.hot",
                        String.format("%.1f", body), String.format("%.0f", st.ambientC)), true);
            }
        }
    }
}
