package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.SoftBody;
import com.gaodynasty.gdynworld.api.physics.Softs;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 机械箱（创造模式）：潜行右键换一种，右键地面放一台。换到「拆除」时右键一台机器拆掉它。
 * {@code /lordera give @s demo:machine_kit}
 */
public final class MachineKit extends ItemScript {
    private static final String FOLDER = "lordera_creation:physics/machines/";

    private enum Kind {
        CAR("DemoCar", 0.9, 5), TURNTABLE("Turntable", 0, 5), GEARS("GearTrain", 0, 4), DYNAMO("Dynamo", 0, 4), LIFT("LiftPlatform", 0, 4),
        SWING("RopeSwing", 0.8, 3), CATAPULT("Catapult", 0, 5), DECK("HoverDeck", 1.5, 9), BALLOON("HotAirBalloon", 0.6, 9), PLANE("Biplane", 3.1, 11), PANEL("ControlPanel", 0, 4), BARREL("Barrel", 0.05, 4), SHAPES("shapes", 0, 5),
        TRAMPOLINE("trampoline", 0, 5), FLAG("flag", 0, 4), JELLY("jelly", 0, 4), BALANCE("balance", 0, 9), REMOVE("", 0, 0);

        final String script;
        /** 原点离地多高、放在玩家前面多远。 */
        final double up, ahead;

        Kind(String script, double up, double ahead) {
            this.script = script;
            this.up = up;
            this.ahead = ahead;
        }
    }

    private final Map<UUID, Kind> kinds = new HashMap<>();

    @Override public String id() {
        return "demo:machine_kit";
    }

    @Override public void configure(ScriptItem def) {
        def.texture("minecraft:item/chest_minecart").stackSize(1);
    }

    @Override public InteractionResult onUse(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
        return use(user, hand);
    }

    @Override public InteractionResult onUseOn(UseOnContext ctx) {
        return use(ctx.getPlayer(), ctx.getHand());
    }

    /** 一堆不是方的：球、木桶、胶囊、水晶。 */
    private void shapes(ServerLevel level, Vec3 at) {
        double s = 0.6;
        drop(level, at.add(-1.5, 1, 0), Colliders.sphere(0.5), Blocks.SLIME_BLOCK.defaultBlockState(), 0.5);
        drop(level, at.add(-0.4, 1, 0.3), Colliders.sphere(0.35), Blocks.STONE.defaultBlockState(), 0);
        drop(level, at.add(0.7, 1, 0), Colliders.cylinder(0.4, 1), Blocks.OAK_LOG.defaultBlockState(), 0);
        drop(level, at.add(1.8, 1.2, 0), Colliders.capsule(0.3, 1.4), Blocks.COPPER_BLOCK.defaultBlockState(), 0);
        drop(level, at.add(0.3, 2.4, 0), Colliders.convex(List.of(new Vec3(s, 0, 0), new Vec3(-s, 0, 0), new Vec3(0, 0, s), new Vec3(0, 0, -s), new Vec3(0, 1, 0), new Vec3(0, -s, 0))),
                Blocks.AMETHYST_BLOCK.defaultBlockState(), 0.2);
    }

    private void drop(ServerLevel level, Vec3 at, Colliders.Shape shape, BlockState look, double bounce) {
        Bodies.create(this, level, shape).at(at).look(look).material(0.6, bounce).keep(FOLDER + "shapes").spawn();
    }

    /** 四条腿的铁架子，中间绷一张有弹性的布。 */
    private void trampoline(ServerLevel level, Vec3 at) {
        List<Colliders.Box> frame = new ArrayList<>();
        for (int i = -1; i <= 1; i += 2) {
            frame.add(new Colliders.Box(new Colliders.Pose(new Vec3(i * 2.1, 1.4, 0)), new Vec3(0.2, 0.2, 4.4)));
            frame.add(new Colliders.Box(new Colliders.Pose(new Vec3(0, 1.4, i * 2.1)), new Vec3(4, 0.2, 0.2)));
            for (int j = -1; j <= 1; j += 2) frame.add(new Colliders.Box(new Colliders.Pose(new Vec3(i * 2.1, 0.65, j * 2.1)), new Vec3(0.2, 1.3, 0.2)));
        }
        RigidBody body = Bodies.create(this, level, new Colliders.Shape(frame)).at(at.add(0, 0.02, 0)).mass(20).look(Blocks.IRON_BLOCK.defaultBlockState()).keep(FOLDER + "trampoline").spawn();
        SoftBody bed = Softs.cloth(this, level, 3.7, 3.7).at(at.add(0, 1.42, 0)).softness(0.01).look(Blocks.BLUE_WOOL.defaultBlockState()).keep(FOLDER + "trampoline").spawn();
        for (Direction d : Direction.Plane.HORIZONTAL) bed.pin(bed.edge(d), body);
    }

    private void flag(ServerLevel level, Vec3 at) {
        RigidBody pole = Bodies.create(this, level, new Colliders.Shape(List.of(
                new Colliders.Box(new Colliders.Pose(new Vec3(0, 0.15, 0)), new Vec3(1.2, 0.3, 1.2)),
                new Colliders.Box(new Colliders.Pose(new Vec3(0, 2.6, 0)), new Vec3(0.15, 4.6, 0.15))))).at(at.add(0, 0.02, 0)).mass(30).look(Blocks.SPRUCE_LOG.defaultBlockState()).keep(FOLDER + "flag").spawn();
        SoftBody flag = Softs.cloth(this, level, 2.4, 1.5).at(at.add(1.35, 4.1, 0)).rotation(new Quaterniond().rotateX(Math.PI / 2)).look(Blocks.RED_WOOL.defaultBlockState()).keep(FOLDER + "flag").spawn();
        flag.pin(flag.edge(Direction.WEST), pole);
        flag.wind(new Vec3(22, 0, 4));
    }

    /** 中间一只脚站着、两头挂着石头的木梁：压弯了，但还撑得住。往两头加方块或者站上去就会断。 */
    private void balance(ServerLevel level, Vec3 at) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) m.put(new BlockPos(x, 0, z), Blocks.POLISHED_ANDESITE.defaultBlockState());
        for (int y = 1; y <= 3; y++) m.put(new BlockPos(0, y, 0), Blocks.POLISHED_ANDESITE.defaultBlockState());
        for (int x = -6; x <= 6; x++) m.put(new BlockPos(x, 4, 0), Blocks.OAK_PLANKS.defaultBlockState());
        for (int s = -1; s <= 1; s += 2) for (int x = 7; x <= 8; x++) for (int y = 4; y <= 5; y++) m.put(new BlockPos(s * x, y, 0), Blocks.STONE.defaultBlockState());
        Bodies.create(this, level).blocks(new Colliders.Pose(new Vec3(-0.5, 0, -0.5)), m).at(at.add(0, 0.02, 0)).keep(FOLDER + "balance").spawn();
    }

    /** 视线碰到的第一块软东西。 */
    private static SoftBody soft(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 step = to.subtract(from).normalize().scale(0.2);
        int n = (int) (from.distanceTo(to) / 0.2) + 2;
        var near = Softs.near(level, from, 24);
        for (int i = 0; i < n && !near.isEmpty(); i++) {
            Vec3 p = from.add(step.scale(i));
            for (SoftBody s : near) if (s.tag().startsWith(FOLDER) && s.point(s.nearest(p)).closerThan(p, 0.3)) return s;
        }
        return null;
    }

    private InteractionResult use(LivingEntity user, InteractionHand hand) {
        if (!(user instanceof ServerPlayer p) || hand != InteractionHand.MAIN_HAND || !p.isCreative()) return InteractionResult.PASS;
        if (p.getCooldowns().isOnCooldown(item())) return InteractionResult.FAIL;
        p.getCooldowns().addCooldown(item(), 5);
        ServerLevel level = p.serverLevel();
        Kind kind = kinds.getOrDefault(p.getUUID(), Kind.CAR);
        Vec3 eye = p.getEyePosition();
        var block = level.clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(20)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (p.isShiftKeyDown()) {
            kind = Kind.values()[(kind.ordinal() + 1) % Kind.values().length];
            kinds.put(p.getUUID(), kind);
            p.displayClientMessage(Component.translatable("message.demo.machine_kit." + kind.name().toLowerCase(java.util.Locale.ROOT)), true);
            return InteractionResult.SUCCESS;
        }
        if (kind == Kind.REMOVE) {
            var hit = Bodies.ray(level, eye, block.getLocation());
            SoftBody cloth = soft(level, eye, hit == null ? block.getLocation() : hit.point());
            if (cloth != null) {
                for (RigidBody b : Bodies.near(level, cloth.center(), 5)) if (b.tag().equals(cloth.tag())) b.close();
                cloth.close();
                return InteractionResult.SUCCESS;
            }
            if (hit == null || !hit.body().tag().startsWith(FOLDER)) return InteractionResult.SUCCESS;
            // 点到门、转盘也整台拆：连着它的底座一起关，底座会带走自己的零件
            for (RigidBody b : Bodies.near(level, hit.point(), 8))
                if (hit.body().active() && b.active() && b != hit.body() && b.tag().equals(hit.body().tag()) && Joints.between(b, hit.body()) != null) b.close();
            for (SoftBody s : Softs.near(level, hit.point(), 5)) if (s.tag().equals(hit.body().tag())) s.close();
            hit.body().close();
            return InteractionResult.SUCCESS;
        }
        if (block.getType() == net.minecraft.world.phys.HitResult.Type.MISS) return InteractionResult.PASS;
        Vec3 flat = Vec3.directionFromRotation(0, p.getYRot());
        Vec3 at = block.getLocation();
        // 点得太近就往前挪，别把自己罩在里面
        double gap = kind.ahead - at.subtract(p.position()).dot(flat);
        if (gap > 0) at = at.add(flat.scale(gap));
        switch (kind) {
            case SHAPES -> shapes(level, at);
            case TRAMPOLINE -> trampoline(level, at);
            case FLAG -> flag(level, at);
            case JELLY -> Softs.jelly(this, level, new Vec3(2, 1.5, 2)).at(at.add(0, 0.9, 0)).softness(0.008).look(Blocks.SLIME_BLOCK.defaultBlockState()).keep(FOLDER + "jelly").spawn();
            case BALANCE -> balance(level, at);
            default -> kind = null;
        }
        if (kind != null) return InteractionResult.SUCCESS;
        kind = kinds.getOrDefault(p.getUUID(), Kind.CAR);
        Bodies.assemble(level, FOLDER + kind.script, at.add(0, kind.up, 0), new Quaterniond().rotationY(Math.atan2(flat.x, flat.z)));
        return InteractionResult.SUCCESS;
    }
}
