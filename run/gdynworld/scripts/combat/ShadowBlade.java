package combat;

import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.AnimationDefs;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.KeyframeAnim;
import com.gaodynasty.gdynworld.api.script.ModelFx;
import com.gaodynasty.gdynworld.api.script.NpcAnimation;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** 有 NPC 模型和手持剑的穿透弹幕。 */
public class ShadowBlade extends NpcScript {
    private static final String SCRIPT = "server:combat/ShadowBlade";
    private static final String OWNER = "gdynworld:shadow_blade_owner";
    private static final String EXPIRES = "gdynworld:shadow_blade_expires";
    private static final String DIRECTION = "gdynworld:shadow_blade_direction";
    private static final String MATERIAL = "server:shadow_god_material";
    private static final ResourceLocation POSE = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/shadow_blade_thrust");
    private static final int TICKS = 25;
    private static final double SPEED = 1.43;
    private static final DustParticleOptions TRAIL = new DustParticleOptions(new Vector3f(0.26F, 0.025F, 0.091F), 1.1F);
    private final Set<UUID> hit = new HashSet<>();
    private long material;

    static void definePose() {
        AnimationDefs.define(POSE, KeyframeAnim.of(TICKS + 2, false, 49)
                .rotation("head", 0, -15, 0, 0).rotation("body", 0, 38, -12, 0)
                .rotation("right_arm", 0, -97, -6, 2).rotation("left_arm", 0, 35, 0, 14)
                .rotation("right_leg", 0, 17, 0, 0).rotation("left_leg", 0, -27, 0, -5));
    }

    static boolean launch(ServerLevel level, GdynNpc caster, Vec3 feet, Vec3 direction) {
        if (!level.hasChunkAt(BlockPos.containing(feet)) || !(caster.getType().create(level) instanceof GdynNpc blade)) return false;
        float yaw = (float) Math.toDegrees(-Math.atan2(direction.x, direction.z));
        blade.moveTo(feet.x, feet.y, feet.z, yaw, 0);
        blade.setYBodyRot(yaw);
        blade.setYHeadRot(yaw);
        blade.setNoAi(true);
        blade.setNoGravity(true);
        blade.setSilent(true);
        blade.setInvisible(false);
        blade.noPhysics = true;
        blade.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
        blade.setDropChance(EquipmentSlot.MAINHAND, 0);
        ShadowPhantom.disableBackpack(blade);
        var data = blade.getPersistentData();
        data.putUUID(OWNER, caster.getUUID());
        data.putLong(EXPIRES, level.getGameTime() + TICKS);
        data.putDouble(DIRECTION + "_x", direction.x);
        data.putDouble(DIRECTION + "_y", direction.y);
        data.putDouble(DIRECTION + "_z", direction.z);
        blade.attachments().add(level.getServer(), SCRIPT, false).on = true;
        return level.addFreshEntity(blade);
    }

    private static boolean isBlade(GdynNpc npc) {
        return npc.getPersistentData().hasUUID(OWNER);
    }

    @Override
    public void onAttach(GdynNpc npc) {
        if (!isBlade(npc)) return;
        ShadowPhantom.disableBackpack(npc);
        npc.noPhysics = true;
        npc.setNoAi(true);
        npc.setNoGravity(true);
        material = ModelFx.apply(npc, MATERIAL, ModelFx.Mode.OVERLAY, 0, 0xFFD4274C, 0);
        NpcAnimation.play(npc, POSE, TICKS);
    }

    @Override
    public void onDetach(GdynNpc npc) {
        if (material != 0) ModelFx.remove(npc, material);
        material = 0;
    }

    @Override
    public boolean acceptsJob(GdynNpc npc, Res res, Channel channel) {
        return !isBlade(npc);
    }

    @Before("hurt")
    public void ignoreDamage(GdynNpc npc, Args args) {
        if (isBlade(npc)) args.cancel(false);
    }

    @Before("canPickUpLoot")
    public void ignorePickup(GdynNpc npc, Args args) {
        if (isBlade(npc)) args.cancel(false);
    }

    @Before(value = "pickUpItem", params = ItemEntity.class)
    public void ignoreItemPickup(GdynNpc npc, Args args) {
        if (isBlade(npc)) args.cancel(null);
    }

    @Before(value = "dropAllDeathLoot", params = {ServerLevel.class, DamageSource.class})
    public void ignoreDrops(GdynNpc npc, Args args) {
        if (isBlade(npc)) args.cancel(null);
    }

    @Before("canBeCollidedWith")
    public void ignoreCollision(GdynNpc npc, Args args) {
        if (isBlade(npc)) args.cancel(false);
    }

    @Before("isPushable")
    public void ignorePush(GdynNpc npc, Args args) {
        if (isBlade(npc)) args.cancel(false);
    }

    @After("tick")
    public void fly(GdynNpc blade, Args args) {
        if (!isBlade(blade) || !(blade.level() instanceof ServerLevel level)) return;
        var data = blade.getPersistentData();
        if (level.getGameTime() >= data.getLong(EXPIRES)) {
            blade.remove(Entity.RemovalReason.KILLED);
            return;
        }
        Vec3 step = new Vec3(data.getDouble(DIRECTION + "_x"), data.getDouble(DIRECTION + "_y"),
                data.getDouble(DIRECTION + "_z")).scale(SPEED);
        Vec3 next = blade.position().add(step);
        BlockPos nextBlock = BlockPos.containing(next);
        if (!level.hasChunkAt(nextBlock) || !level.getWorldBorder().isWithinBounds(nextBlock)) {
            blade.remove(Entity.RemovalReason.KILLED);
            return;
        }
        Vec3 from = blade.position().add(0, 0.87, 0);
        if (level.getEntity(data.getUUID(OWNER)) instanceof GdynNpc caster) {
            hitEnemies(level, caster, from, from.add(step));
        }
        blade.move(MoverType.SELF, step);
        blade.setDeltaMovement(Vec3.ZERO);
        blade.hasImpulse = true;
        if ((blade.tickCount + blade.getId()) % 4 == 0) {
            level.sendParticles(TRAIL, from.x, from.y, from.z, 2, 0.16, 0.22, 0.16, 0.018);
        }
    }

    private void hitEnemies(ServerLevel level, GdynNpc caster, Vec3 from, Vec3 to) {
        AABB swept = new AABB(from, to).inflate(0.48, 0.62, 0.48);
        for (GdynNpc target : level.getEntitiesOfClass(GdynNpc.class, swept,
                candidate -> !isBlade(candidate) && Fight.isEnemy(caster, candidate) && !hit.contains(candidate.getUUID()))) {
            AABB box = target.getBoundingBox().inflate(0.48, 0.62, 0.48);
            if (!box.contains(from) && box.clip(from, to).isEmpty()) continue;
            hit.add(target.getUUID());
            target.hurt(caster.damageSources().indirectMagic(caster, caster), 8);
        }
    }
}
