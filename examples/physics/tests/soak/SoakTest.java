package soak;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.SoftBody;
import com.gaodynasty.gdynworld.api.physics.Softs;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 按随机数乱来：造、砸、拆、炸、连、存了再读，什么都不该报错、飞走或者留下来。出问题时按种子重放。 */
public class SoakTest extends ScriptTest {
    private static final String[] MACHINES = {"DemoCar", "HoverDeck", "Biplane", "HotAirBalloon", "Turntable", "GearTrain", "Catapult", "RopeSwing", "LiftPlatform", "ControlPanel"};
    private static final Block[] BLOCKS = {Blocks.OAK_PLANKS, Blocks.STONE, Blocks.IRON_BLOCK, Blocks.SLIME_BLOCK, Blocks.GLASS, Blocks.OAK_STAIRS, Blocks.STONE_SLAB, Blocks.CHEST, Blocks.TORCH,
            Blocks.LEVER, Blocks.OAK_FENCE, Blocks.OBSIDIAN, Blocks.WHITE_WOOL, Blocks.OAK_DOOR, Blocks.WATER, Blocks.TNT, Blocks.REDSTONE_BLOCK, Blocks.PISTON};
    private static final int MOST = 24;

    @Test(sizeX = 48, sizeZ = 48, timeout = 3000, values = {11, 12, 13, 14})
    @Coroutine
    public void chaos(TestSite t, double seed) {
        Random r = new Random((long) seed);
        List<LivingEntity> mobs = new ArrayList<>();
        List<String> did = new ArrayList<>();
        double fastest = 0;
        String quick = "";
        t.fill(8, 0, 8, 20, 3, 20, Blocks.STONE.defaultBlockState());
        t.fill(9, 0, 9, 19, 3, 19, Blocks.WATER.defaultBlockState());
        t.fill(-20, 0, -20, -10, 0, -10, Blocks.ICE.defaultBlockState());
        for (int i = 0; i < 6; i++) {
            if (i % 2 == 0) mobs.add(t.spawn(EntityType.COW, i * 3 - 8, 0, 2));
            else mobs.add(t.spawn(EntityType.ZOMBIE, i * 3 - 8, 0, 2));
        }
        for (int round = 0; round < 500; round++) {
            String what = act(t, r);
            did.add(what);
            if (did.size() > 12) did.removeFirst();
            sleep(1 + r.nextInt(4));
            for (RigidBody b : mine(t)) {
                Vec3 p = b.position(), v = b.velocity();
                if (!Double.isFinite(p.x + p.y + p.z + v.x + v.y + v.z)) fail(t, "not finite", did);
                if (v.length() > fastest) {
                    fastest = v.length();
                    quick = String.format("%.0f m=%.2f at %.0f after %s, joints %d, parts %d", fastest, b.mass(), p.y, String.join(" | ", did), Joints.of(b).size(), b.parts().size()) + (Joints.of(b).isEmpty() ? "" : who(b));
                }
                if (v.length() > 1000) fail(t, "speed " + v.length(), did, b);
                if (p.y > t.at(0, 400, 0).y) fail(t, "flew away", did, b);
                if (b.mass() <= 0 || !Double.isFinite(b.mass())) fail(t, "mass " + b.mass(), did);
            }
            if (!Bodies.available(t.level())) fail(t, "physics off", did);
        }
        t.note("fastest", quick);
        t.note("left", mine(t).size());
        for (RigidBody b : mine(t)) b.close();
        for (SoftBody s : Softs.near(t.level(), t.at(0, 0, 0), 400)) s.close();
        for (LivingEntity m : mobs) {
            t.expect("mob in place", !Double.isNaN(m.getY()) && m.getY() < t.at(0, 200, 0).y);
            m.discard();
        }
        sleep(3);
        t.expect("nothing left", mine(t).size()).is(0);
        t.expect("no joints left", Joints.all(t.level()).size()).is(0);
    }

    private static String who(RigidBody b) {
        var out = new StringBuilder(String.format("m=%.2f v=%s blocks=%d parts=%s", b.mass(), b.velocity(), b.pieces().size(), b.parts()));
        for (var j : Joints.of(b)) out.append(String.format(" [%s to %s, apart %.1f, force %.0f]", j.kind(), j.second() == null ? "world" : "m=" + (j.first() == b ? j.second() : j.first()).mass(), j.at().distanceTo(j.atSecond()), j.force()));
        return out.toString();
    }

    private static void fail(TestSite t, String what, List<String> did, RigidBody b) {
        t.note("who", who(b));
        for (RigidBody x : mine(t)) x.close();   // 别留给下一项
        fail(t, what, did);
    }

    private static void fail(TestSite t, String what, List<String> did) {
        t.note("last", String.join(" | ", did));
        t.expect(what, false);
    }

    private static List<RigidBody> mine(TestSite t) {
        return Bodies.near(t.level(), t.at(0, 0, 0), 1000);
    }

    private static Quaterniond turn(Random r) {
        return new Quaterniond().rotateXYZ(r.nextDouble() * 6, r.nextDouble() * 6, r.nextDouble() * 6);
    }

    private static Vec3 way(Random r, double size) {
        return new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).scale(size);
    }

    private static Vec3 spot(TestSite t, Random r, double y) {
        return t.at(r.nextInt(36) - 18, y, r.nextInt(36) - 18);
    }

    private String act(TestSite t, Random r) {
        var level = t.level();
        List<RigidBody> all = mine(t);
        RigidBody b = all.isEmpty() ? null : all.get(r.nextInt(all.size())), c = all.isEmpty() ? null : all.get(r.nextInt(all.size()));
        int kind = r.nextInt(24);
        if (all.size() >= MOST) kind = 23;
        if (b == null && kind > 4) kind = r.nextInt(5);
        switch (kind) {
            case 0, 1 -> {
                String m = MACHINES[r.nextInt(MACHINES.length)];
                Bodies.assemble(level, "lordera_creation:physics/machines/" + m, spot(t, r, 1 + r.nextInt(12)), r.nextBoolean() ? new Quaterniond() : turn(r));
                return "machine " + m;
            }
            case 2, 3 -> {
                Map<BlockPos, BlockState> cells = new HashMap<>();
                BlockPos p = BlockPos.ZERO;
                for (int i = 0, n = 1 + r.nextInt(80); i < n; i++) {
                    cells.put(p, BLOCKS[r.nextInt(BLOCKS.length)].defaultBlockState());
                    p = p.offset(r.nextInt(3) - 1, r.nextInt(5) == 0 ? r.nextInt(3) - 1 : 0, r.nextInt(3) - 1);
                }
                cells.put(BlockPos.ZERO, Blocks.STONE.defaultBlockState());
                Bodies.create(this, level).blocks(new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), cells).at(spot(t, r, 3 + r.nextInt(12))).rotation(turn(r))
                        .velocity(way(r, 6), way(r, 2)).keep("test:soak").spawn();
                return "ship " + cells.size();
            }
            case 4 -> {
                Colliders.Shape s = switch (r.nextInt(4)) {
                    case 0 -> Colliders.sphere(0.2 + r.nextDouble());
                    case 1 -> Colliders.capsule(0.3, 1.5);
                    case 2 -> Colliders.cylinder(0.5, 0.4);
                    default -> Colliders.box(0.1 + r.nextDouble() * 3, 0.1 + r.nextDouble(), 0.1 + r.nextDouble() * 2);
                };
                Bodies.create(this, level, s).look(Blocks.COPPER_BLOCK.defaultBlockState()).at(spot(t, r, 2 + r.nextInt(10))).velocity(way(r, 15), way(r, 8)).spawn();
                return "solid";
            }
            case 5 -> {
                b.velocity(way(r, r.nextInt(6) == 0 ? 40 : 12), way(r, 4));
                return "throw";
            }
            case 6 -> {
                Vec3 at = spot(t, r, 1);
                level.explode(null, at.x, at.y, at.z, 1 + r.nextInt(4), Level.ExplosionInteraction.TNT);
                return "explode";
            }
            case 7, 8, 9 -> {
                if (b.pieces().isEmpty()) return "no piece";
                BlockPiece p = b.pieces().get(r.nextInt(b.pieces().size()));
                List<BlockPos> cells = new ArrayList<>();
                p.each((at, s) -> cells.add(at));
                if (cells.isEmpty()) return "empty piece";
                for (int i = 0, n = 1 + r.nextInt(6); i < n; i++) {
                    BlockPos at = cells.get(r.nextInt(cells.size()));
                    if (r.nextInt(3) == 0) p.destroy(at, true);
                    else p.set(at.offset(r.nextInt(3) - 1, r.nextInt(3) - 1, r.nextInt(3) - 1), BLOCKS[r.nextInt(BLOCKS.length)].defaultBlockState());
                    if (!b.active()) return "dug away";
                }
                return "blocks";
            }
            case 10 -> {
                if (b.parts().isEmpty()) return "no part";
                String p = b.parts().get(r.nextInt(b.parts().size()));
                b.breakOff(p);
                return "break off " + p;
            }
            case 11 -> {
                b.close();
                return "close";
            }
            case 12 -> {
                if (b == c) return "same";
                Vec3 at = b.position().lerp(c.position(), 0.5);
                switch (r.nextInt(5)) {
                    case 0 -> Joints.fix(this, b, c);
                    case 1 -> Joints.ball(this, b, c, at);
                    case 2 -> Joints.hinge(this, b, c, at, new Vec3(0, 1, 0));
                    case 3 -> Joints.rope(this, b, b.position(), c, c.position());
                    default -> Joints.slider(this, b, null, b.position(), new Vec3(1, 0, 0));
                }
                return "join";
            }
            case 13 -> {
                var js = Joints.of(b);
                if (!js.isEmpty()) js.get(r.nextInt(js.size())).close();
                return "unjoin";
            }
            case 14 -> {
                b.teleport(spot(t, r, 1 + r.nextInt(8)), turn(r));
                return "teleport";
            }
            case 15 -> {
                int x = r.nextInt(36) - 18, z = r.nextInt(36) - 18, y = r.nextInt(4) - 1;
                t.set(x, y, z, r.nextInt(3) == 0 ? Blocks.AIR.defaultBlockState() : BLOCKS[r.nextInt(BLOCKS.length)].defaultBlockState());
                return "terrain";
            }
            case 16 -> {
                if (Softs.near(level, t.at(0, 0, 0), 300).size() > 4) return "enough cloth";
                if (r.nextBoolean()) Softs.jelly(this, level, new Vec3(1.5, 1, 1.5)).at(spot(t, r, 4)).spawn();
                else Softs.cloth(this, level, 3, 3).at(spot(t, r, 5)).spawn();
                return "soft";
            }
            case 17 -> {
                if (r.nextInt(4) != 0) return "no reopen";
                t.reopen();
                return "reopen";
            }
            case 18 -> {
                b.pushAt(b.position().add(way(r, 1)), way(r, b.mass() * 10));
                return "push";
            }
            case 19 -> {
                if (Bodies.land(b) == Bodies.Landing.DONE) return "landed";
                return "cannot land";
            }
            case 20 -> {
                int x = r.nextInt(30) - 15, z = r.nextInt(30) - 15;
                BlockPos a = BlockPos.containing(t.at(x, -1, z));
                List<BlockPos> cells = new ArrayList<>();
                BlockPos.betweenClosed(a, a.offset(3, 2, 3)).forEach(p -> cells.add(p.immutable()));
                Bodies.lift(this, level, cells, k -> k.velocity(new Vec3(0, 8, 0), way(r, 1)));
                return "lift";
            }
            case 21 -> {
                b.strength(r.nextInt(3) * 0.5);
                return "strength";
            }
            case 22 -> {
                Bodies.blast(level, spot(t, r, 1), 12, 30);
                return "blast";
            }
            default -> {
                for (int i = 0; i < Math.max(1, all.size() - MOST + 4); i++) all.get(i).close();
                return "trim";
            }
        }
    }
}
