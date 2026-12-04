package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;

/**
 * 战斗作为步骤，战斗是："重复{如果目标在我的武器到达处 }攻击它(武器本身的循环),否则——接近它 ——下面写得完全一样。
 */
public final class Fight {
    private Fight() {}

    public static double noticeRange(GdynNpc npc) {
        return npc.getAttributeValue(Attributes.FOLLOW_RANGE);
    }

    /** 谁算敌人。TODO:派系一旦存在派系就攻击关系。 */
    public static boolean isEnemy(GdynNpc npc, Entity e) {
        if (!(e instanceof LivingEntity living) || !living.isAlive() || e instanceof Player) {
            return false;
        }
        if (e instanceof GdynNpc other) {
            return hostile(npc, other);
        }
        return isHostileKind(e);
    }

    /**
     * 两个 NPC 是不是敌对：两方的关系是 {@link com.gaodynasty.gdynworld.api.script.Relation#HOSTILE}（不同的两方默认敌对，
     * 结盟 / 中立的不打）。无主的不和任何人敌对。
     */
    public static boolean hostile(GdynNpc a, GdynNpc b) {
        if (a.level().isClientSide) {
            return a.faction() != null && b.faction() != null && com.gaodynasty.gdynworld.internal.faction.PlayerInfoSync.relation(
                    com.gaodynasty.gdynworld.internal.faction.Factions.sideOf(a.faction()),
                    com.gaodynasty.gdynworld.internal.faction.Factions.sideOf(b.faction()))
                    == com.gaodynasty.gdynworld.api.script.Relation.HOSTILE;
        }
        return relation(a, b) == com.gaodynasty.gdynworld.api.script.Relation.HOSTILE;
    }

    /** 两个 NPC 两方的关系（服务端）。 */
    public static com.gaodynasty.gdynworld.api.script.Relation relation(GdynNpc a, GdynNpc b) {
        return com.gaodynasty.gdynworld.internal.faction.Factions.get(a.getServer()).relation(a.ownerKey(), b.ownerKey());
    }

    /** 原版的敌对生物，史莱姆和岩浆怪暂时不算（它们满地乱跳，NPC 会一直追着跑）。 */
    public static boolean isHostileKind(Entity e) {
        return e instanceof Enemy && !(e instanceof net.minecraft.world.entity.monster.Slime);
    }

    /** 一个可能会出现或消失的目标 (通过扫描选择，或通过指令确定). */
    public static final class Target {
        private int id = -1;

        public void set(@Nullable LivingEntity entity) {
            id = entity != null ? entity.getId() : -1;
        }

        @Nullable
        public LivingEntity get(GdynNpc npc) {
            return id >= 0 && npc.level().getEntity(id) instanceof LivingEntity e && e.isAlive() ? e : null;
        }

        public boolean present(GdynNpc npc) {
            return get(npc) != null;
        }
    }

    /**
     * 与目标战斗：在到达时进行攻击，否则会靠近({@code mayMove = false}:只有攻击，从不接近——保持位置),在目标存在时进行跑步。从不自己成功。
     */
    public static Node engage(Target target, boolean mayMove) {
        Node fallback = mayMove ? Moves.approach(target::get) : Moves.guard();
        var choices = new UtilitySelector<>(LivingEntity.class, target::get, fallback, 10, "lordera:combat/utility")
                .withCandidate((npc, enemy) -> {
                    Weapons.Weapon weapon = Weapons.of(npc);
                    return weapon.inReach(npc, enemy)
                            ? new UtilitySelector.Choice(1, () -> Nodes.uses(
                                    com.gaodynasty.gdynworld.api.script.BodyParts.HANDS.bit(), weapon.attack(target::get)))
                            : null;
                });
        return Nodes.repeat(choices);
    }
}
