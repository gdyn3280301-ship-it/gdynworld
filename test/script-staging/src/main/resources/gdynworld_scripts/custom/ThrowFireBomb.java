package custom;

import com.gaodynasty.gdynworld.api.script.Autonomy;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Fx;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.api.script.Tasks;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/** 用背包里的火焰弹投掷一次性燃烧弹。 */
public class ThrowFireBomb extends NpcScript {
    private static final String NO_AMMO = "effect.ThrowFireBomb.throwBomb.no_ammo";
    private static final String LAUNCH_FAILED = "effect.ThrowFireBomb.throwBomb.launch_failed";
    private static final int THROW_RANGE = 10;
    private static final int THROW_COOLDOWN = 40;
    private static final float THROW_SPEED = 1.2F;
    private static final double SNOWBALL_AIR_DRAG = 0.99F;
    private static final double SNOWBALL_GRAVITY = 0.03;
    // 优先于普通反击，低于玩家下令。
    private static final int AUTO_THROW_PRIORITY = 13;
    private static final int FIRE_COLOR = 0xFFFF6A24;
    private static final float BLAST_POWER = 0.65F;
    private static final double BURN_RADIUS = 2.5;
    private static final float BURN_SECONDS = 4.0F;
    private static final int GROUND_FIRE_RADIUS = 3;

    @Param
    private boolean autoThrow = true;
    private long nextThrowAt = Long.MIN_VALUE;

    @Update(interval = 10)
    public void tryAutoThrow(GdynNpc npc) {
        if (!autoThrow || Autonomy.obeying(npc) || !Autonomy.beats(AUTO_THROW_PRIORITY, Autonomy.busy(npc))
                || !canThrow(npc).isReady()) {
            return;
        }

        for (LivingEntity enemy : Gdyn.Npcs.enemies(npc, THROW_RANGE)) {
            if (inThrowRange(npc, enemy)) {
                Autonomy.propose(npc, AUTO_THROW_PRIORITY, throwTask(enemy.position(), enemy, false));
                return;
            }
        }
    }

    @Effect(target = TargetType.POINT, range = THROW_RANGE, cooldown = THROW_COOLDOWN, color = FIRE_COLOR,
            when = "canThrow", modes = {"direct", "lob"})
    public NpcTask throwBomb(GdynNpc npc, SkillTarget target) {
        return throwTask(target.pos(), null, target.isMode("lob"));
    }

    private NpcTask throwTask(Vec3 point, LivingEntity enemy, boolean lob) {
        Node launch = Nodes.action("throw_fire_bomb", unit -> {
            if (!(unit.level() instanceof ServerLevel level)) {
                return Node.Status.FAILURE;
            }
            if (enemy != null && (!autoThrow || Autonomy.obeying(unit) || !inThrowRange(unit, enemy))) {
                return Node.Status.FAILURE;
            }
            if (level.getGameTime() < nextThrowAt) {
                return Node.Status.FAILURE;
            }
            ItemStack ammo = Gdyn.Items.take(unit.backpack(), Items.FIRE_CHARGE, 1);
            if (ammo.isEmpty()) {
                unit.fail(NO_AMMO);
                return Node.Status.FAILURE;
            }

            FireBomb bomb = new FireBomb(level, unit);
            Vec3 aim;
            float speed = THROW_SPEED;
            if (lob) {
                aim = lobVelocity(point.subtract(bomb.position()));
                speed = (float) aim.length();
            } else if (enemy == null) {
                aim = point.subtract(bomb.position()).normalize().add(0, 0.15, 0);
            } else {
                Vec3 towardsEnemy = enemy.position().add(0, enemy.getBbHeight() * 0.5, 0).subtract(bomb.position());
                double travelTicks = towardsEnemy.horizontalDistance() / THROW_SPEED;
                // 补偿原版雪球在预计飞行时间内的下落。
                double lift = 0.015 * travelTicks * Math.max(0, travelTicks - 1);
                aim = towardsEnemy.add(0, lift, 0);
                unit.getLookControl().setLookAt(enemy, 30.0F, 30.0F);
            }
            bomb.shoot(aim.x, aim.y, aim.z, speed, 0.0F);
            if (!level.addFreshEntity(bomb)) {
                Gdyn.Items.give(unit, ammo);
                unit.fail(LAUNCH_FAILED);
                return Node.Status.FAILURE;
            }
            nextThrowAt = level.getGameTime() + THROW_COOLDOWN;
            if (!lob) unit.swing(InteractionHand.MAIN_HAND);
            level.playSound(null, unit.getX(), unit.getY(), unit.getZ(), SoundEvents.FIRECHARGE_USE,
                    SoundSource.NEUTRAL, 0.7F, 1.1F);
            return Node.Status.SUCCESS;
        });

        if (!lob) return Tasks.of(launch);
        return Tasks.of(
                Nodes.run("lob_fire_bomb", unit -> {
                    unit.getNavigation().stop();
                    unit.getLookControl().setLookAt(point);
                    unit.swing(InteractionHand.MAIN_HAND);
                }),
                Nodes.waitTicks("lob_fire_bomb", 2, unit -> unit.getLookControl().setLookAt(point)),
                launch);
    }

    private static Vec3 lobVelocity(Vec3 offset) {
        int flightTicks = 34 + (int) Math.min(8.0, offset.horizontalDistance() * 0.6);
        // 雪球每刻先按当前速度移动，再衰减速度并施加重力。
        double dragSum = (1.0 - Math.pow(SNOWBALL_AIR_DRAG, flightTicks)) / (1.0 - SNOWBALL_AIR_DRAG);
        double drop = SNOWBALL_GRAVITY * (flightTicks - dragSum) / (1.0 - SNOWBALL_AIR_DRAG);
        return new Vec3(offset.x / dragSum, (offset.y + drop) / dragSum, offset.z / dragSum);
    }

    Usable canThrow(GdynNpc npc) {
        if (npc.level().getGameTime() < nextThrowAt) {
            return Usable.disabled("gui.gdynworld.skill.cooling");
        }
        return Usable.when(Gdyn.Items.count(npc.backpack(), Items.FIRE_CHARGE) > 0, NO_AMMO);
    }

    private static boolean inThrowRange(GdynNpc npc, LivingEntity enemy) {
        return enemy.isAlive() && enemy.level() == npc.level() && npc.distanceToSqr(enemy) <= THROW_RANGE * THROW_RANGE
                && npc.hasLineOfSight(enemy) && (!(enemy instanceof GdynNpc other) || Gdyn.World.hostile(npc, other));
    }

    /** 沿用雪球的实体类型、同步与飞行，服务端执行脚本写的命中逻辑。 */
    private static final class FireBomb extends Snowball {
        FireBomb(ServerLevel level, GdynNpc thrower) {
            super(level, thrower);
            setItem(new ItemStack(Items.GLASS_BOTTLE));
        }

        @Override
        protected void onHit(HitResult hit) {
            if (!(level() instanceof ServerLevel server)) {
                return;
            }
            Vec3 center = hit.getLocation();
            server.explode(this, center.x, center.y, center.z, BLAST_POWER, Level.ExplosionInteraction.NONE);
            server.playSound(null, center.x, center.y, center.z, SoundEvents.GLASS_BREAK, SoundSource.NEUTRAL, 1.0F, 1.15F);
            if (getOwner() instanceof GdynNpc thrower) {
                if (EventHooks.canEntityGrief(server, thrower)) {
                    igniteGround(server, BlockPos.containing(center));
                }
                var area = AABB.ofSize(center, BURN_RADIUS * 2, BURN_RADIUS * 2, BURN_RADIUS * 2);
                for (GdynNpc target : server.getEntitiesOfClass(GdynNpc.class, area)) {
                    if (target.position().distanceToSqr(center) <= BURN_RADIUS * BURN_RADIUS
                            && Gdyn.World.hostile(thrower, target)) {
                        target.igniteForSeconds(BURN_SECONDS);
                    }
                }
            }
            Fx.at(server, center, Fx.BURST, FIRE_COLOR);
            server.sendParticles(ParticleTypes.FLAME, center.x, center.y, center.z, 26, 0.65, 0.2, 0.65, 0.03);
            discard();
        }

        private static void igniteGround(ServerLevel level, BlockPos center) {
            for (int dx = -GROUND_FIRE_RADIUS; dx <= GROUND_FIRE_RADIUS; dx++) {
                for (int dz = -GROUND_FIRE_RADIUS; dz <= GROUND_FIRE_RADIUS; dz++) {
                    if (dx * dx + dz * dz <= GROUND_FIRE_RADIUS * GROUND_FIRE_RADIUS) {
                        igniteColumn(level, center.offset(dx, 0, dz));
                    }
                }
            }
        }

        private static void igniteColumn(ServerLevel level, BlockPos column) {
            for (int dy = -1; dy <= 1; dy++) {
                BlockPos pos = column.above(dy);
                if (!level.isInWorldBounds(pos) || !level.isLoaded(pos)
                        || !level.getWorldBorder().isWithinBounds(pos) || !level.isEmptyBlock(pos)) {
                    continue;
                }
                BlockPos floor = pos.below();
                if (!level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)) {
                    continue;
                }
                var fire = BaseFireBlock.getState(level, pos);
                if (fire.canSurvive(level, pos) && level.setBlockAndUpdate(pos, fire)) {
                    return;
                }
            }
        }

        @Override
        public boolean shouldBeSaved() {
            return false;
        }
    }
}
