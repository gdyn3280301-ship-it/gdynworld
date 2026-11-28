package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * How an NPC fights depends on what it holds: one {@link Weapon} strategy per kind of weapon. Each
 * strategy says when the target is in reach and gives the attack as a sequence of steps (so its
 * phases show in the UI and drive the animation). Everything that touches the world is vanilla:
 * {@code doHurtTarget} for hits, vanilla arrows for bows. Scripts can add strategies.
 */
public final class Weapons {
    /** A way of fighting. The first registered one that fits the NPC is used (bow before melee). */
    public interface Weapon {
        boolean fits(GdynNpc npc);

        boolean inReach(GdynNpc npc, LivingEntity target);

        /** How far it can engage without moving (for hold position). */
        double reach(GdynNpc npc);

        /** One attack cycle against the target (wind-up, strike, recover...). */
        Node attack(Function<GdynNpc, LivingEntity> target);
    }

    private static final List<Weapon> WEAPONS = new ArrayList<>(List.of(new Bow(), new Melee()));

    private Weapons() {}

    /** Scripts: add a weapon strategy, tried before the built-in ones. */
    public static void register(Weapon weapon) {
        WEAPONS.add(0, weapon);
    }

    public static Weapon of(GdynNpc npc) {
        for (Weapon w : WEAPONS) {
            if (w.fits(npc)) {
                return w;
            }
        }
        return WEAPONS.get(WEAPONS.size() - 1);
    }

    // ---- melee: wind up, strike (vanilla doHurtTarget), recover ----

    static final class Melee implements Weapon {
        static final int WIND_UP = 6;
        static final int RECOVER = 10;

        @Override
        public boolean fits(GdynNpc npc) {
            return true;
        }

        @Override
        public boolean inReach(GdynNpc npc, LivingEntity target) {
            return npc.isWithinMeleeAttackRange(target) && npc.getSensing().hasLineOfSight(target);
        }

        @Override
        public double reach(GdynNpc npc) {
            return 3.0;
        }

        @Override
        public Node attack(Function<GdynNpc, LivingEntity> target) {
            return Nodes.sequence(
                    Nodes.waitTicks("melee_wind_up", WIND_UP, npc -> {
                        npc.getNavigation().stop();
                        LivingEntity t = target.apply(npc);
                        if (t != null) {
                            npc.getLookControl().setLookAt(t, 30.0F, 30.0F);
                        }
                    }),
                    Nodes.run("melee_strike", npc -> {
                        LivingEntity t = target.apply(npc);
                        if (t != null) {
                            npc.swing(InteractionHand.MAIN_HAND);
                            npc.doHurtTarget(t);
                        }
                    }),
                    Nodes.waitTicks("melee_recover", RECOVER, npc -> {}));
        }
    }

    // ---- bow: draw (vanilla bow pose), release a vanilla arrow, recover ----

    static final class Bow implements Weapon {
        static final double RANGE = 15.0;
        static final int DRAW = 20;
        static final int RECOVER = 10;

        @Override
        public boolean fits(GdynNpc npc) {
            return npc.getMainHandItem().getItem() instanceof BowItem && arrowSlot(npc) >= 0;
        }

        @Override
        public boolean inReach(GdynNpc npc, LivingEntity target) {
            return npc.distanceTo(target) <= RANGE && npc.getSensing().hasLineOfSight(target);
        }

        @Override
        public double reach(GdynNpc npc) {
            return RANGE;
        }

        @Override
        public Node attack(Function<GdynNpc, LivingEntity> target) {
            Node draw = new Node() {
                private int left;

                @Override
                public void start(GdynNpc npc) {
                    left = DRAW;
                    npc.startUsingItem(InteractionHand.MAIN_HAND);
                }

                @Override
                public Node.Status tick(GdynNpc npc) {
                    npc.getNavigation().stop();
                    LivingEntity t = target.apply(npc);
                    if (t != null) {
                        npc.getLookControl().setLookAt(t, 30.0F, 30.0F);
                    }
                    return --left <= 0 ? Node.Status.SUCCESS : Node.Status.RUNNING;
                }

                @Override
                public void stop(GdynNpc npc) {
                    npc.stopUsingItem();
                }

                @Override
                public String phase() {
                    return Nodes.PREFIX + "bow_draw";
                }
            };
            return Nodes.sequence(draw,
                    Nodes.run("bow_release", npc -> {
                        LivingEntity t = target.apply(npc);
                        if (t != null) {
                            shoot(npc, t);
                        }
                    }),
                    Nodes.waitTicks("bow_recover", RECOVER, npc -> {}));
        }

        private static int arrowSlot(GdynNpc npc) {
            var backpack = npc.backpack();
            for (int i = 0; i < backpack.getSlots(); i++) {
                if (backpack.getStackInSlot(i).is(Items.ARROW)) {
                    return i;
                }
            }
            return -1;
        }

        private static void shoot(GdynNpc npc, LivingEntity target) {
            int slot = arrowSlot(npc);
            if (slot < 0) {
                return;
            }
            ItemStack weapon = npc.getMainHandItem();
            ItemStack ammo = npc.backpack().extractItem(slot, 1, false);
            AbstractArrow arrow = ProjectileUtil.getMobArrow(npc, ammo, 1.0F, weapon);
            double dx = target.getX() - npc.getX();
            double dy = target.getY(1.0 / 3.0) - arrow.getY();
            double dz = target.getZ() - npc.getZ();
            double flat = Math.sqrt(dx * dx + dz * dz);
            arrow.shoot(dx, dy + flat * 0.2, dz, 1.6F, 4.0F);
            npc.playSound(SoundEvents.ARROW_SHOOT, 1.0F, 1.0F / (npc.getRandom().nextFloat() * 0.4F + 0.8F));
            npc.level().addFreshEntity(arrow);
            weapon.hurtAndBreak(1, npc, EquipmentSlot.MAINHAND);
        }
    }
}
