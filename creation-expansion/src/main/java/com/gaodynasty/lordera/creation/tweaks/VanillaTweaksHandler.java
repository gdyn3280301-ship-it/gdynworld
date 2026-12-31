package com.gaodynasty.lordera.creation.tweaks;

import com.gaodynasty.lordera.creation.CreationExpansion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 创造附属「原版调整」实时生效事件处理器：
 * 爆炸与破块、陆地/冰面划船制动、鞘翅烟花限制、人造下界门上限、火把有限燃烧与遇雨熄灭、物品物理负重与重力倍率。
 */
@EventBusSubscriber(modid = CreationExpansion.MOD_ID)
public final class VanillaTweaksHandler {
    private static final ResourceLocation WEIGHT_SPEED_MOD =
            ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "weight_speed");
    private static final ResourceLocation WEIGHT_JUMP_MOD =
            ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "weight_jump");
    private static final ResourceLocation GRAVITY_SCALE_MOD =
            ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "gravity_scale");

    private static final Map<ResourceKey<Level>, Set<BlockPos>> PORTALS = new ConcurrentHashMap<>();
    /** 追踪玩家放置的火把：(维度 -> (坐标 -> 放置刻))，仅在开启火把限制时写入，零全图扫描。 */
    private static final Map<ResourceKey<Level>, Map<BlockPos, Long>> TORCHES = new ConcurrentHashMap<>();

    private VanillaTweaksHandler() {}

    @SubscribeEvent
    static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        VanillaTweaksConfig cfg = VanillaTweaksConfig.get();
        Entity src = event.getExplosion().getDirectSourceEntity();
        if (src instanceof PrimedTnt) {
            if (cfg.disableTntBlockDamage || cfg.tntDamageMultiplier <= 0.001) {
                event.getAffectedBlocks().clear();
            }
        } else if (src instanceof Creeper && cfg.disableCreeperGriefing) {
            event.getAffectedBlocks().clear();
        }
    }

    @SubscribeEvent
    static void onLivingDamage(LivingIncomingDamageEvent event) {
        VanillaTweaksConfig cfg = VanillaTweaksConfig.get();
        if (Math.abs(cfg.tntDamageMultiplier - 1.0) < 0.001) return;
        if (event.getSource().getDirectEntity() instanceof PrimedTnt) {
            if (cfg.tntDamageMultiplier <= 0.001) {
                event.setCanceled(true);
            } else {
                event.setAmount((float) (event.getAmount() * cfg.tntDamageMultiplier));
            }
        }
    }

    @SubscribeEvent
    static void onBoatTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Boat boat) || boat.level().isClientSide()) return;
        if (!VanillaTweaksConfig.get().forbidLandBoating) return;
        if (!boat.isInWater() && !boat.isInLava() && boat.onGround()) {
            Vec3 v = boat.getDeltaMovement();
            double horizSq = v.x * v.x + v.z * v.z;
            if (horizSq > 0.0004) {
                boat.setDeltaMovement(v.x * 0.2, v.y, v.z * 0.2);
                boat.hurtMarked = true;
            }
        }
    }

    @SubscribeEvent
    static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!VanillaTweaksConfig.get().disableElytraBoost) return;
        if (event.getEntity().isFallFlying() && event.getItemStack().is(Items.FIREWORK_ROCKET)) {
            event.setCanceled(true);
            if (event.getEntity() instanceof ServerPlayer sp) {
                sp.displayClientMessage(Component.translatable("message.lordera_creation.tweaks.elytra_boost_disabled"), true);
            }
        }
    }

    @SubscribeEvent
    static void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        VanillaTweaksConfig cfg = VanillaTweaksConfig.get();
        if (!cfg.limitedTorches && !cfg.rainExtinguishesTorches) return;
        BlockState placed = event.getPlacedBlock();
        if (isBurnableTorch(placed)) {
            TORCHES.computeIfAbsent(sl.dimension(), k -> new ConcurrentHashMap<>())
                    .put(event.getPos().immutable(), sl.getGameTime());
        }
    }

    @SubscribeEvent
    static void onPortalSpawn(BlockEvent.PortalSpawnEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        VanillaTweaksConfig cfg = VanillaTweaksConfig.get();
        BlockPos pos = event.getPos();

        int maxSize = cfg.maxNetherPortalSize;
        if (maxSize > 0) {
            int spanX = spanAir(sl, pos, 1, 0, 0) + spanAir(sl, pos, -1, 0, 0) + 1;
            int spanZ = spanAir(sl, pos, 0, 0, 1) + spanAir(sl, pos, 0, 0, -1) + 1;
            int w = Math.max(spanX, spanZ);
            int h = spanAir(sl, pos, 0, 1, 0) + spanAir(sl, pos, 0, -1, 0) + 1;
            if (w > maxSize || h > maxSize) {
                event.setCanceled(true);
                notifyNearest(sl, pos, Component.translatable("message.lordera_creation.tweaks.portal_too_large", maxSize));
                return;
            }
        }

        int maxCount = cfg.maxNetherPortalsPerWorld;
        if (maxCount > 0) {
            Set<BlockPos> tracked = PORTALS.computeIfAbsent(sl.dimension(), k -> Collections.synchronizedSet(new HashSet<>()));
            synchronized (tracked) {
                tracked.removeIf(p -> sl.isLoaded(p) && !sl.getBlockState(p).is(Blocks.NETHER_PORTAL));
                if (tracked.size() >= maxCount) {
                    event.setCanceled(true);
                    notifyNearest(sl, pos, Component.translatable("message.lordera_creation.tweaks.portal_limit", tracked.size(), maxCount));
                    return;
                }
                tracked.add(pos.immutable());
            }
        }
    }

    /** 每 10 刻（0.5s）低开销结算：玩家物品负重、重力倍率；每 20 刻（1s）结算火把燃尽与淋雨熄灭。 */
    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        int tick = server.getTickCount();
        VanillaTweaksConfig cfg = VanillaTweaksConfig.get();

        // 1. 物品负重 + 重力倍率（每 10 刻检查一次）
        if (tick % 10 == 0) {
            double gravScale = cfg.worldGravityScale;
            boolean weightOn = cfg.enableItemWeight;
            double maxCarry = Math.max(50.0, cfg.maxCarryKg);
            double elytraLim = Math.max(20.0, cfg.elytraWeightLimitKg);

            for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                applyGravity(sp, gravScale);
                if (!weightOn || sp.isCreative() || sp.isSpectator()) {
                    clearWeightModifiers(sp);
                    continue;
                }
                double load = ItemWeight.playerLoadKg(sp);
                applyWeightEffects(sp, load, maxCarry, elytraLim, tick % 40 == 0);
            }
        }

        // 2. 火把有限燃烧 & 淋雨熄灭（每 20 刻检查已登记火把）
        if (tick % 20 == 0 && (cfg.limitedTorches || cfg.rainExtinguishesTorches) && !TORCHES.isEmpty()) {
            long maxTicks = Math.max(1L, cfg.torchBurnMinutes) * 60L * 20L;
            for (ServerLevel sl : server.getAllLevels()) {
                Map<BlockPos, Long> map = TORCHES.get(sl.dimension());
                if (map == null || map.isEmpty()) continue;
                long now = sl.getGameTime();
                boolean raining = cfg.rainExtinguishesTorches && sl.isRaining();
                Iterator<Map.Entry<BlockPos, Long>> it = map.entrySet().iterator();
                while (it.hasNext()) {
                    var e = it.next();
                    BlockPos pos = e.getKey();
                    if (!sl.isLoaded(pos)) continue;
                    BlockState st = sl.getBlockState(pos);
                    if (!isBurnableTorch(st)) {
                        it.remove();
                        continue;
                    }
                    boolean expired = cfg.limitedTorches && (now - e.getValue() >= maxTicks);
                    boolean rainedOut = raining && sl.isRainingAt(pos);
                    if (expired || rainedOut) {
                        sl.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        sl.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.35F, 1.6F);
                        sl.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5,
                                5, 0.1, 0.1, 0.1, 0.02);
                        it.remove();
                    }
                }
            }
        }
    }

    private static void applyGravity(ServerPlayer sp, double scale) {
        AttributeInstance attr = sp.getAttribute(Attributes.GRAVITY);
        if (attr == null) return;
        double delta = scale - 1.0;
        if (Math.abs(delta) < 0.001) {
            if (attr.hasModifier(GRAVITY_SCALE_MOD)) attr.removeModifier(GRAVITY_SCALE_MOD);
            return;
        }
        AttributeModifier cur = attr.getModifier(GRAVITY_SCALE_MOD);
        if (cur == null || Math.abs(cur.amount() - delta) > 0.001) {
            attr.addOrUpdateTransientModifier(new AttributeModifier(GRAVITY_SCALE_MOD, delta, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    private static void applyWeightEffects(ServerPlayer sp, double loadKg, double maxCarryKg, double elytraLimKg, boolean notify) {
        double ratio = loadKg / maxCarryKg;
        // 轻载（<= 35% 上限）：100% 原版手感
        double speedPenalty = 0.0;
        double jumpPenalty = 0.0;
        if (ratio > 1.0) {
            speedPenalty = -0.65;
            jumpPenalty = -0.55;
        } else if (ratio > 0.65) {
            double t = (ratio - 0.65) / 0.35;
            speedPenalty = -0.15 - t * 0.35;
            jumpPenalty = -0.10 - t * 0.25;
        } else if (ratio > 0.35) {
            double t = (ratio - 0.35) / 0.30;
            speedPenalty = -t * 0.15;
        }

        updateMod(sp.getAttribute(Attributes.MOVEMENT_SPEED), WEIGHT_SPEED_MOD, speedPenalty);
        updateMod(sp.getAttribute(Attributes.JUMP_STRENGTH), WEIGHT_JUMP_MOD, jumpPenalty);

        // 超重时鞘翅升力不足无法持续飞行
        if (loadKg > elytraLimKg && sp.isFallFlying()) {
            sp.stopFallFlying();
            sp.displayClientMessage(Component.translatable("message.lordera_creation.tweaks.elytra_overweight",
                    (int) Math.round(loadKg), (int) Math.round(elytraLimKg)), true);
        } else if (notify && ratio > 0.85) {
            sp.displayClientMessage(Component.translatable("message.lordera_creation.tweaks.overweight",
                    (int) Math.round(loadKg), (int) Math.round(maxCarryKg)), true);
        }
    }

    private static void clearWeightModifiers(ServerPlayer sp) {
        updateMod(sp.getAttribute(Attributes.MOVEMENT_SPEED), WEIGHT_SPEED_MOD, 0.0);
        updateMod(sp.getAttribute(Attributes.JUMP_STRENGTH), WEIGHT_JUMP_MOD, 0.0);
    }

    private static void updateMod(AttributeInstance attr, ResourceLocation id, double amount) {
        if (attr == null) return;
        if (Math.abs(amount) < 0.001) {
            if (attr.hasModifier(id)) attr.removeModifier(id);
            return;
        }
        AttributeModifier cur = attr.getModifier(id);
        if (cur == null || Math.abs(cur.amount() - amount) > 0.005) {
            attr.addOrUpdateTransientModifier(new AttributeModifier(id, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    private static boolean isBurnableTorch(BlockState st) {
        return st.is(Blocks.TORCH) || st.is(Blocks.WALL_TORCH);
    }

    private static int spanAir(ServerLevel level, BlockPos origin, int dx, int dy, int dz) {
        int count = 0;
        for (int i = 1; i <= 24; i++) {
            BlockPos p = origin.offset(dx * i, dy * i, dz * i);
            var st = level.getBlockState(p);
            if (!st.isAir() && !st.is(Blocks.FIRE) && !st.is(Blocks.NETHER_PORTAL)) break;
            count++;
        }
        return count;
    }

    private static void notifyNearest(ServerLevel level, BlockPos pos, Component msg) {
        ServerPlayer nearest = null;
        double best = 16.0 * 16.0;
        for (ServerPlayer sp : level.players()) {
            double d = sp.blockPosition().distSqr(pos);
            if (d < best) {
                best = d;
                nearest = sp;
            }
        }
        if (nearest != null) nearest.displayClientMessage(msg, true);
    }
}
