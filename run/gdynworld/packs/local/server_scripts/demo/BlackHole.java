package demo;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.api.script.Shaders;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 黑洞：右键在前面开一个，把地上的方块一块块吸起来，转着圈吞掉，十二秒后合上，没吞完的掉回地上。
 * 方块离地的那一下看不出来（{@link Bodies#lift}）。登记成建筑的、基岩、液体吸不动。要创造模式或者二级 OP。
 * {@code /lordera give @s demo:black_hole}
 */
public final class BlackHole extends ItemScript {
    private static final int LIFE = 240, REACH = 9, MOST = 80, EACH = 4;

    @Override
    public String id() {
        return "demo:black_hole";
    }

    @Override
    public void configure(ScriptItem def) {
        def.texture("minecraft:item/ender_pearl").stackSize(1);
    }

    @Override
    public InteractionResult onUse(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
        if (!(user instanceof ServerPlayer p)) return InteractionResult.SUCCESS;
        if (!p.isCreative() && !p.hasPermissions(2)) return InteractionResult.PASS;
        if (p.getCooldowns().isOnCooldown(item())) return InteractionResult.FAIL;
        p.getCooldowns().addCooldown(item(), LIFE);
        Vec3 eye = p.getEyePosition(), to = eye.add(p.getLookAngle().scale(22));
        var hit = p.level().clip(new net.minecraft.world.level.ClipContext(eye, to, net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, p));
        open(p.serverLevel(), hit.getLocation().add(0, 5, 0));
        return InteractionResult.SUCCESS;
    }

    /** 开一个。 */
    public Hole open(ServerLevel level, Vec3 at) {
        var h = new Hole(level, at);
        Shaders.at(level, at, "local:black_hole", Shaders.billboard(7).ticks(LIFE));
        level.playSound(null, at.x, at.y, at.z, SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.BLOCKS, 3, 0.5F);
        h.tick();
        return h;
    }

    public final class Hole {
        private final ServerLevel level;
        private final Vec3 at;
        /** 由近到远，还没吸的。 */
        private final List<BlockPos> left = new ArrayList<>();
        private final List<RigidBody> flying = new ArrayList<>();
        private int age;
        /** 吸起来几块、吞掉几块。 */
        public int lifted, eaten;

        private Hole(ServerLevel level, Vec3 at) {
            this.level = level;
            this.at = at;
            BlockPos c = BlockPos.containing(at);
            for (BlockPos p : BlockPos.betweenClosed(c.offset(-REACH, -REACH, -REACH), c.offset(REACH, REACH, REACH)))
                if (Vec3.atCenterOf(p).distanceToSqr(at) < REACH * REACH && level.isLoaded(p) && !level.getBlockState(p).isAir()) left.add(p.immutable());
            left.sort(Comparator.comparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(at)));
        }

        public boolean done() {
            return age >= LIFE;
        }

        private void tick() {
            if (age++ >= LIFE) return;   // 松手，剩下的自己掉下去
            flying.removeIf(b -> !b.active());
            if (age > 15 && age < LIFE - 50) lift();
            for (RigidBody b : flying) pull(b);
            for (Entity e : level.getEntities((Entity) null, AABB.ofSize(at, REACH * 3, REACH * 3, REACH * 3), e -> !e.isSpectator() && !(e instanceof Player p && p.getAbilities().flying))) {
                Vec3 to = at.subtract(e.getBoundingBox().getCenter());
                double far = to.length();
                if (far < 1.3 && !(e instanceof Player)) {
                    if (e instanceof ItemEntity) e.discard();
                    else e.hurt(level.damageSources().fellOutOfWorld(), 4);
                }
                if (far > 0.5 && far < REACH * 1.5) Physics.kick(e, to.scale((0.05 + 0.6 / (far + 1)) * 2.4 / far));
            }
            Gdyn.later(level, 1, this::tick);
        }

        /** 每刻从最近的里挑几块露在外面的。 */
        private void lift() {
            List<BlockPos> now = new ArrayList<>();
            double wide = Math.min(REACH, 4 + age * 0.06);
            for (var it = left.iterator(); it.hasNext() && now.size() < EACH && flying.size() + now.size() < MOST; ) {
                BlockPos p = it.next();
                if (Vec3.atCenterOf(p).distanceToSqr(at) > wide * wide) break;
                if (level.getBlockState(p).isAir()) {
                    it.remove();
                    continue;
                }
                if (level.random.nextInt(3) != 0 || now.stream().anyMatch(q -> q.distManhattan(p) == 1)) continue;   // 挨着的会连成一块
                boolean bare = false;
                for (Direction d : Direction.values()) bare |= level.getBlockState(p.relative(d)).isAir();
                if (!bare) continue;
                now.add(p);
                it.remove();
            }
            if (now.isEmpty()) return;
            var up = Bodies.lift(BlackHole.this, level, now, b -> b.group("demo:hole").ignore(Bodies.WORLD, "demo:hole"));
            lifted += up.size();
            flying.addAll(up);
        }

        private void pull(RigidBody b) {
            Vec3 to = at.subtract(b.center());
            double far = to.length();
            if (far < 1.2) {
                b.close();
                eaten++;
                return;
            }
            Vec3 way = to.scale(1 / far), side = new Vec3(0, 1, 0).cross(way), v = b.velocity();
            // 越近越快，绕着转，往里收；想要的速度和现在的差多少就推多少
            Vec3 want = way.scale(3 + 10 / far).add(side.scale(9 / Math.sqrt(far)));
            Vec3 a = want.subtract(v).scale(0.12).add(0, b.gravity() * 0.05, 0);
            b.push(a.scale(b.mass()));
        }
    }
}
