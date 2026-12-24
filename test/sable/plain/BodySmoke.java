package com.gaodynasty.gdynworld.crystaltest;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.internal.physics.backend.BodySync;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** 内置物理后端在真世界里：每个测试用自己的一块强加载区块，地板在 y = 150。 */
@GameTestHolder("gdynworld_crystal_test")
@PrefixGameTestTemplate(false)
public final class BodySmoke {
    private static final int FLOOR = 150;

    static final class Owner extends RuleScript {}

    private static final class Site {
        final ServerLevel level;
        final int cx, cz;
        final double x, z;
        final Owner owner = new Owner();

        Site(GameTestHelper test, int slot, BlockState floor) {
            level = test.getLevel();
            cx = 40 + slot * 4;
            cz = 40;
            level.setChunkForced(cx, cz, true);
            level.getChunk(cx, cz);
            x = cx * 16 + 8;
            z = cz * 16 + 8;
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());   // 自然刷的怪会挡路
            level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, new net.minecraft.world.phys.AABB(x - 30, FLOOR - 100, z - 30, x + 30, FLOOR + 60, z + 30)).forEach(net.minecraft.world.entity.Entity::discard);
            if (floor != null) for (int i = 0; i < 16; i++) for (int j = 0; j < 16; j++) level.setBlock(new BlockPos(cx * 16 + i, FLOOR, cz * 16 + j), floor, 2);
        }

        Bodies.Builder box(double dx, double y, double dz) {
            return Bodies.create(owner, level, Colliders.box(1, 1, 1)).at(new Vec3(x + dx, FLOOR + 1 + y, z + dz)).look(Blocks.STONE.defaultBlockState());
        }

        void done(GameTestHelper test) {
            owner.engineCloseOwned();
            level.setChunkForced(cx, cz, false);
            test.succeed();
        }
    }

    /** 等这块区块真的开始推进实体再开始。 */
    private static void ready(GameTestHelper test, int slot, BlockState floor, java.util.function.Consumer<Site> then) {
        var s = new Site(test, slot, floor);
        wait(test, 150, () -> s.level.isPositionEntityTicking(BlockPos.containing(s.x, FLOOR, s.z)), "Chunk never ticked", () -> then.accept(s));
    }

    private static void near(GameTestHelper test, double a, double b, double eps, String what) {
        System.out.println("BODY_SMOKE " + what + " " + a + " expected " + b);
        test.assertTrue(Math.abs(a - b) <= eps, what + ": " + a + " expected " + b);
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 400)
    public static void stackSleepsThenDigWakes(GameTestHelper test) {
        ready(test, 0, Blocks.STONE.defaultBlockState(), s -> {
        List<RigidBody> stack = new ArrayList<>();
        for (int i = 0; i < 10; i++) stack.add(s.box(0, 0.5 + i, 0).spawn());
        test.runAfterDelay(80, () -> {
            for (int i = 0; i < 10; i++) {
                near(test, stack.get(i).position().y, FLOOR + 1.5 + i, 0.06, "stack " + i);
                test.assertTrue(stack.get(i).asleep(), "stack awake " + i);
            }
            for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) s.level.setBlock(BlockPos.containing(s.x + i, FLOOR, s.z + j), Blocks.AIR.defaultBlockState(), 3);
            test.runAfterDelay(15, () -> {
                test.assertTrue(stack.getFirst().position().y < FLOOR, "Did not fall after digging " + stack.getFirst().position());
                s.done(test);
            });
        });
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 400)
    public static void fastAndSlab(GameTestHelper test) {
        ready(test, 1, Blocks.STONE_SLAB.defaultBlockState(), s -> {
        var hits = new AtomicInteger();
        var fast = s.box(-4, 60, 0).velocity(new Vec3(0, -300, 0), Vec3.ZERO).spawn();
        fast.onHit(s.owner, 20, h -> hits.incrementAndGet());
        var small = Bodies.create(s.owner, s.level, Colliders.box(0.25, 0.25, 0.25)).at(new Vec3(s.x + 4, FLOOR + 40, s.z)).velocity(new Vec3(0, -200, 0), Vec3.ZERO).spawn();
        var calm = s.box(0, 1, 0).spawn();
        test.runAfterDelay(80, () -> {
            near(test, fast.position().y, FLOOR + 1, 0.05, "fast on slab");
            near(test, small.position().y, FLOOR + 0.625, 0.05, "small on slab");
            near(test, calm.position().y, FLOOR + 1, 0.05, "calm on slab");
            test.assertTrue(hits.get() > 0, "No hit event");
            s.done(test);
        });
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 400)
    public static void blast(GameTestHelper test) {
        ready(test, 2, Blocks.STONE.defaultBlockState(), s -> {
        List<RigidBody> all = new ArrayList<>();
        for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) all.add(s.box(i * 1.5, 0.5, j * 1.5).spawn());
        test.runAfterDelay(20, () -> {
            s.level.explode(null, s.x, FLOOR + 1.2, s.z + 0.7, 4, Level.ExplosionInteraction.NONE);
            test.runAfterDelay(4, () -> {
                double top = 0;
                for (var b : all) top = Math.max(top, b.velocity().length());
                System.out.println("BODY_SMOKE blast speed " + top);
                test.assertTrue(top > 4 && top < 40, "Explosion speed " + top);
                s.done(test);
            });
        });
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 400)
    public static void mobStandsAndRides(GameTestHelper test) {
        ready(test, 3, Blocks.STONE.defaultBlockState(), s -> {
        var deck = Bodies.create(s.owner, s.level, Colliders.box(5, 1, 5)).at(new Vec3(s.x, FLOOR + 1.5, s.z)).mass(50).material(0.05, 0).spawn();
        var pig = EntityType.PIG.create(s.level);
        pig.setNoAi(false);
        pig.goalSelector.removeAllGoals(g -> true);
        pig.setPos(s.x, FLOOR + 4, s.z);
        s.level.addFreshEntity(pig);
        test.runAfterDelay(40, () -> {
            near(test, pig.getY(), FLOOR + 2, 0.05, "pig on deck");
            test.assertTrue(pig.onGround(), "pig not on ground");
            double at = pig.getX() - deck.position().x;
            for (int i = 0; i < 20; i++) test.runAfterDelay(i, () -> deck.push(new Vec3(18, 0, 0)));   // 慢慢推，猛推一下本来就会滑
            test.runAfterDelay(35, () -> {
                double moved = deck.position().x - s.x;
                System.out.println("BODY_SMOKE ride deck=" + moved + " drift=" + (pig.getX() - deck.position().x - at));
                test.assertTrue(moved > 1, "Deck did not slide " + moved);
                test.assertTrue(Math.abs(pig.getX() - deck.position().x - at) < 0.4, "Pig slid off");
                pig.discard();
                s.done(test);
            });
        });
        });
    }

    /** 被平台推着走不能冲掉自己这一步的碰撞结果；蹭着走不算撞死，一直走不动才算。 */
    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 400)
    public static void scrapeKeepsSprint(GameTestHelper test) {
        var scrape = new com.gaodynasty.gdynworld.internal.physics.movement.Scrape();
        int stops = 0;
        for (int i = 0; i < 100; i++) {
            scrape.note(i, i % 2 == 0 ? 0 : 1);   // 碰一下、离一下
            if (scrape.blocked()) stops++;
        }
        test.assertTrue(stops == 0, "Alternating contact stopped sprinting " + stops);
        for (int i = 100; i < 112; i++) scrape.note(i, 0);
        test.assertTrue(scrape.blocked(), "Dead stop not detected");
        scrape.note(140, 0.5);
        test.assertTrue(!scrape.blocked(), "Did not recover");
        ready(test, 10, Blocks.STONE.defaultBlockState(), s -> {
            var pig = EntityType.PIG.create(s.level);
            pig.goalSelector.removeAllGoals(g -> true);
            pig.setPos(s.x, FLOOR + 1, s.z);
            s.level.addFreshEntity(pig);
            var wall = Bodies.create(s.owner, s.level, Colliders.box(1, 2, 3)).at(new Vec3(s.x + 1.5, FLOOR + 2, s.z)).mass(500).material(0, 0).spawn();
            test.runAfterDelay(20, () -> {
                double x = pig.getX();
                wall.velocity(new Vec3(-3, 0, 0), Vec3.ZERO);
                test.runAfterDelay(1, () -> {
                    // 实体推进之后、下一次平台推进之后：标记只能由它自己的移动改
                    pig.setNoAi(true);
                    pig.horizontalCollision = true;
                    test.runAfterDelay(8, () -> {
                        test.assertTrue(pig.getX() < x - 0.1, "Wall did not push the pig " + pig.getX());
                        test.assertTrue(pig.horizontalCollision, "Carry cleared the collision flag");
                        test.assertTrue(pig.onGround(), "Carry cleared the ground flag");
                        pig.discard();
                        s.done(test);
                    });
                });
            });
        });
    }

    /** 贴着歪的东西起跳，高度和平地一样；被推着时还算踩在地上。 */
    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 400)
    public static void jumpAgainstTilted(GameTestHelper test) {
        ready(test, 11, Blocks.STONE.defaultBlockState(), s -> {
            double[] tilt = {0, 0.35, -0.35};   // 平地对照、往外倒（像陡坡）、往里压（像屋檐）
            var pigs = new net.minecraft.world.entity.animal.Pig[3];
            double[] top = new double[3];
            for (int k = 0; k < 3; k++) {
                double z = s.z - 5 + k * 5;
                if (k > 0) Bodies.create(s.owner, s.level, Colliders.box(2, 4, 3)).at(new Vec3(s.x + 2.3, FLOOR + 3.2, z))
                        .rotation(new Quaterniond().rotateZ(-tilt[k])).mass(5000).gravityScale(0).spawn();
                var pig = pigs[k] = EntityType.PIG.create(s.level);
                pig.goalSelector.removeAllGoals(g -> true);
                pig.setPos(s.x, FLOOR + 1, z);
                s.level.addFreshEntity(pig);
            }
            each(test, 60, i -> {
                for (int k = 0; k < 3; k++) {
                    if (i == 40) top[k] = 0;
                    pigs[k].setDeltaMovement(0.12, i == 40 ? 0.42 : pigs[k].getDeltaMovement().y, 0);
                    if (i > 40) top[k] = Math.max(top[k], pigs[k].getY() - FLOOR - 1);
                }
            });
            test.runAfterDelay(61, () -> {
                System.out.println("BODY_SMOKE jump " + java.util.Arrays.toString(top) + " x=" + (pigs[1].getX() - s.x) + "," + (pigs[2].getX() - s.x));
                test.assertTrue(top[0] > 1.1 && top[1] > top[0] - 0.05 && top[2] > top[0] - 0.05, "Jump was cut " + java.util.Arrays.toString(top));
                for (var p : pigs) p.discard();
                s.done(test);
            });
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 400)
    public static void mobPushesCrate(GameTestHelper test) {
        ready(test, 4, Blocks.STONE.defaultBlockState(), s -> {
        var crate = Bodies.create(s.owner, s.level, Colliders.box(1, 1, 1)).at(new Vec3(s.x + 1.2, FLOOR + 1.5, s.z)).mass(0.5).material(0.3, 0).spawn();
        var pig = EntityType.PIG.create(s.level);
        pig.goalSelector.removeAllGoals(g -> true);
        pig.setPos(s.x, FLOOR + 1, s.z);
        s.level.addFreshEntity(pig);
        each(test, 50, i -> {
            if (i >= 10) pig.setDeltaMovement(0.15, pig.getDeltaMovement().y, 0);
        });
        test.runAfterDelay(55, () -> {
            System.out.println("BODY_SMOKE push crate=" + (crate.position().x - s.x - 1.2) + " pig=" + (pig.getX() - s.x));
            test.assertTrue(crate.position().x > s.x + 1.7, "Crate not pushed " + crate.position());
            test.assertTrue(pig.getX() < crate.position().x - 0.8, "Pig inside the crate");
            pig.discard();
            s.done(test);
        });
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 400)
    public static void joints(GameTestHelper test) {
        ready(test, 5, null, s -> {
        // 挂在世界上的摆、焊在一起的两块、会断的一根、带弹簧的一扇
        var bob = s.box(-5, 20, 0).spawn();
        var swing = Joints.hinge(s.owner, bob, null, bob.position().add(0, 0, 2), new Vec3(1, 0, 0));
        var a = s.box(0, 20, 0).gravityScale(0).spawn();
        var b = s.box(2, 20, 0).gravityScale(0).spawn();
        var weld = Joints.fix(s.owner, a, b);
        a.push(new Vec3(0, 0, 4));
        var weak = s.box(5, 20, 0).spawn();
        var broke = new AtomicBoolean();
        var thread = Joints.hinge(s.owner, weak, null, weak.position().add(0, 1, 0), new Vec3(1, 0, 0));
        thread.breakAt(5, 0).onBreak(() -> broke.set(true));
        var door = s.box(0, 25, 5).gravityScale(0).spawn();
        var leaf = s.box(1.2, 25, 5).gravityScale(0).spawn();
        var hinge = Joints.hinge(s.owner, door, leaf, door.position().add(0.6, 0, 0), new Vec3(0, 1, 0)).limits(-90, 45);
        hinge.servo(80, 40, 8, 100);
        test.runAfterDelay(60, () -> {
            near(test, bob.position().distanceTo(new Vec3(s.x - 5, FLOOR + 21, s.z + 2)), 2, 0.05, "pendulum length");
            test.assertTrue(Math.abs(swing.angle()) > 1, "Pendulum never moved");
            near(test, a.position().distanceTo(b.position()), 2, 0.03, "weld length");
            var rel = a.orientation(new Quaterniond()).conjugate().mul(b.orientation(new Quaterniond()));
            near(test, Math.abs(rel.w), 1, 1e-3, "weld angle");
            test.assertTrue(b.position().z > s.z + 0.5, "Weld did not carry");
            test.assertTrue(broke.get() && !thread.active(), "Weak joint survived");
            near(test, hinge.angle(), 45, 2, "servo against the limit");
            a.close();
            test.assertTrue(!weld.active() && b.active(), "Joint outlived its body");
            s.done(test);
        });
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 400)
    public static void forces(GameTestHelper test) {
        ready(test, 6, Blocks.STONE.defaultBlockState(), s -> {
        var hover = s.box(0, 10, 0).mass(3).spawn();
        var handle = Physics.attach(hover, (body, out) -> out.accel(0, body.gravity(), 0));
        var wind = s.box(4, 0.5, 0).spawn();
        var region = Physics.region(s.level, new net.minecraft.world.phys.AABB(wind.position(), wind.position()).inflate(1), (body, out) -> out.force(2, 0, 0));
        // 重心偏在一头的复合形状
        var ell = Bodies.create(s.owner, s.level, Colliders.combine(Colliders.box(1, 1, 1),
                Colliders.compound(new Colliders.Box(new Colliders.Pose(new Vec3(1, 0, 0), new Quaterniond().rotateY(0.4)), new Vec3(2, 0.5, 0.5)))))
                .at(new Vec3(s.x - 4, FLOOR + 1.5, s.z)).spawn();
        test.runAfterDelay(60, () -> {
            near(test, hover.position().y, FLOOR + 11, 0.3, "hover");
            test.assertTrue(wind.asleep(), "Constant weak force keeps the body awake");
            test.assertTrue(ell.position().y > FLOOR + 1.2 && ell.position().y < FLOOR + 1.7, "Compound " + ell.position());
            var ray = Bodies.ray(s.level, wind.position().add(0, 5, 0), wind.position().add(0, -5, 0));
            test.assertTrue(ray != null && ray.body() == wind && Math.abs(ray.distance() - 4.5) < 0.03 && ray.normal().y > 0.99, "Ray " + ray);
            handle.close();
            region.close();
            s.done(test);
        });
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 400)
    public static void unloadFreezeAndSave(GameTestHelper test) {
        ready(test, 7, Blocks.STONE.defaultBlockState(), s -> {
        String tag = "test:keep";
        for (var b : Bodies.kept(s.level, tag)) b.close();
        var a = s.box(0, 5, 0).keep(tag).spawn();
        var b = s.box(2, 5, 0).mass(4).keep(tag).spawn();
        var joint = Joints.hinge(s.owner, a, b, a.position().add(1, 0, 0), new Vec3(0, 0, 1)).limits(-30, 60);
        var rope = Joints.rope(s.owner, a, a.position(), b, b.position()).range(0, 3);
        var geared = Joints.custom(s.owner, b, null, b.position(), new Quaterniond()).free(Joints.Axis.values()).motor(Joints.Axis.TURN_X, 10, 0.001);
        s.owner.engineCloseOwned();
        test.assertTrue(a.active() && joint.active(), "Kept bodies belong to the world");
        test.runAfterDelay(40, () -> {
            s.level.setChunkForced(s.cx, s.cz, false);
            wait(test, 200, () -> !a.simulated() && !b.simulated(), "Did not freeze", () -> {
                Vec3 at = a.position();
                s.level.getDataStorage().save();
                net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
                var end = s.level.getServer().getLevel(Level.END);
                try {
                    var root = s.level.getServer().getWorldPath(LevelResource.ROOT);
                    var from = root.resolve("data/lordera_bodies.dat");
                    test.assertTrue(Files.isRegularFile(from), "Not saved");
                    // 换一个还没有物理的维度读同一份存档，等于重启后读回来
                    if (end != null) {
                        Files.createDirectories(root.resolve("DIM1/data"));
                        Files.copy(from, root.resolve("DIM1/data/lordera_bodies.dat"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        var cache = net.minecraft.world.level.storage.DimensionDataStorage.class.getDeclaredField("cache");
                        cache.setAccessible(true);
                        ((java.util.Map<?, ?>) cache.get(end.getDataStorage())).remove("lordera_bodies");
                        var temp = Bodies.create(s.owner, end, Colliders.box(1, 1, 1)).at(new Vec3(0, 90, 0)).spawn();
                        var back = Bodies.kept(end, tag);
                        System.out.println("BODY_SMOKE restored " + back.size() + " at " + back.getFirst().position());
                        test.assertTrue(back.size() == 2 && back.stream().anyMatch(x -> x.id().equals(a.id()) && x.position().distanceTo(at) < 1e-6)
                                && back.stream().anyMatch(x -> x.mass() == 4), "Bodies not restored");
                        var first = back.stream().filter(x -> x.id().equals(a.id())).findFirst().get();
                        var second = back.stream().filter(x -> x.id().equals(b.id())).findFirst().get();
                        var links = Backends.of(end).joints(first);
                        test.assertTrue(links.size() == 2 && links.stream().anyMatch(x -> x instanceof Joints.Rope) && Joints.between(second, null) instanceof Joints.Custom, "Joints not restored " + links);
                        back.getFirst().close();
                        for (var x : back) x.close();
                        temp.close();
                        Files.delete(root.resolve("DIM1/data/lordera_bodies.dat"));
                    } else System.out.println("BODY_SMOKE no second dimension, restore not checked");
                } catch (java.io.IOException | ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
                s.level.setChunkForced(s.cx, s.cz, true);
                wait(test, 100, a::simulated, "Did not thaw", () -> {
                    test.runAfterDelay(10, () -> {
                        test.assertTrue(a.position().distanceTo(at) < 0.2 && joint.active(), "Moved while unloaded " + at + " " + a.position());
                        a.close();
                        b.close();
                        test.assertTrue(!joint.active(), "Joint leaked");
                        s.done(test);
                    });
                });
            });
        });
        });
    }

    /** 每刻一次。一个接一个登记：在回调里一次登记很多会撑坏测试框架正在遍历的表。 */
    private static void each(GameTestHelper test, int ticks, java.util.function.IntConsumer body) {
        step(test, 0, ticks, body);
    }

    private static void step(GameTestHelper test, int i, int ticks, java.util.function.IntConsumer body) {
        if (i >= ticks) return;
        body.accept(i);
        test.runAfterDelay(1, () -> step(test, i + 1, ticks, body));
    }

    private static void wait(GameTestHelper test, int left, java.util.function.BooleanSupplier ok, String what, Runnable then) {
        if (ok.getAsBoolean()) {
            then.run();
            return;
        }
        test.assertTrue(left > 0, what);
        test.runAfterDelay(1, () -> wait(test, left - 1, ok, what, then));
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 400)
    public static void packet(GameTestHelper test) {
        var q = new Quaterniond().rotateXYZ(1, 2, 3).normalize();
        var pose = new Colliders.Pose(new Vec3(1000.25, 70, -3000.125), q);
        double[] p = {1001.123, 65.5, -2999.9, -q.x, -q.y, -q.z, -q.w};
        var sent = new BodySync.Payload(Level.OVERWORLD.location(), 1234, new BlockPos(1000, 64, -3000), new int[]{5, 6},
                List.of(new BodySync.Add(7, Colliders.box(1, 2, 3), Blocks.BARREL.defaultBlockState(), null, pose, true, List.of(), new byte[0], List.of(), new byte[0], new int[0],
                        com.gaodynasty.gdynworld.internal.physics.backend.BuildRules.NONE)), new int[]{99}, p);
        var buf = new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), test.getLevel().registryAccess());
        BodySync.Payload.CODEC.encode(buf, sent);
        var got = BodySync.Payload.CODEC.decode(buf);
        test.assertTrue(buf.readableBytes() == 0 && got.time() == 1234 && got.gone().length == 2 && got.ids()[0] == 99, "Packet header");
        test.assertTrue(got.adds().getFirst().block() == Blocks.BARREL.defaultBlockState() && got.adds().getFirst().shape().equals(Colliders.box(1, 2, 3)), "Packet add");
        for (int i = 0; i < 3; i++) near(test, got.poses()[i], p[i], 1e-3, "packet position");
        double dot = 0;
        for (int i = 3; i < 7; i++) dot += got.poses()[i] * p[i];
        near(test, Math.abs(dot), 1, 1e-6, "packet rotation");
        test.succeed();
    }

    /** 连着倒箱子到 960 个，按正常节拍走，看主线程最慢一刻。 */
    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 900, batch = "wand")
    public static void wand(GameTestHelper test) {
        var s = new Site(test, 12, Blocks.STONE.defaultBlockState());
        var random = new java.util.Random(5);
        double[] worst = new double[3], sum = new double[3];
        long[] last = {System.nanoTime()};
        each(test, 300, i -> {
            if (i < 160 && i % 4 == 0) {
                double top = 0;
                var hit = Bodies.ray(s.level, new Vec3(s.x, FLOOR + 60, s.z), new Vec3(s.x, FLOOR, s.z));
                if (hit != null) top = hit.point().y - FLOOR - 1;
                for (int k = 0; k < 24; k++) {
                    double e = 0.6 + random.nextDouble() * 0.6;
                    var b = Bodies.create(s.owner, s.level, Colliders.box(e, e, e)).at(new Vec3(s.x + k % 3 * 1.4 - 1.4, FLOOR + 1 + top + 3 + k / 9 * 1.6 + e, s.z + k / 3 % 3 * 1.4 - 1.4))
                            .rotation(new Quaterniond().rotateXYZ(random.nextDouble(), random.nextDouble(), random.nextDouble())).look(Blocks.STONE.defaultBlockState()).keep("test:wand").spawn();
                    b.onHit(s.owner, 2.5 * b.mass(), h -> {});
                }
            }
            double ms = Physics.stats().nanos() / 1e6;
            worst[i / 100] = Math.max(worst[i / 100], ms);
            sum[i / 100] += ms / 100;
            if (ms > 15) System.out.println("BODY_SMOKE wand slow tick " + i + " " + ms + " " + Backends.of(s.level).stats(s.level));
            if (i % 50 == 49) System.out.println("BODY_SMOKE wand " + i + " " + Backends.of(s.level).stats(s.level));
            long rest = 50_000_000 - (System.nanoTime() - last[0]);
            if (rest > 0) java.util.concurrent.locks.LockSupport.parkNanos(rest);
            last[0] = System.nanoTime();
        });
        test.runAfterDelay(301, () -> {
            System.out.println("BODY_SMOKE wand main avg=" + java.util.Arrays.toString(sum) + " worst=" + java.util.Arrays.toString(worst));
            for (var b : Bodies.kept(s.level, "test:wand")) b.close();
            s.done(test);
        });
    }

    /** 200 个箱子倒在一起，看主线程和后台各花多少。 */
    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 900, batch = "load")
    public static void load(GameTestHelper test) {
        ready(test, 9, Blocks.STONE.defaultBlockState(), s -> {
        for (int i = 0; i < 200; i++) s.box(i % 5 * 1.3 - 2.6, 1 + i / 25 * 1.4, i / 5 % 5 * 1.3 - 2.6).rotation(new Quaterniond().rotateXYZ(i, i * 2, i * 3)).spawn();
        long[] sum = new long[2];
        each(test, 400, i -> {
            if (i >= 40 && i % 10 == 0) s.level.explode(null, s.x, FLOOR + 1.5, s.z, 3, Level.ExplosionInteraction.NONE);
            if (i < 300) return;
            sum[0] += Physics.stats().nanos();
            sum[1]++;
        });
        test.runAfterDelay(401, () -> {
            System.out.println("BODY_SMOKE load main=" + sum[0] / sum[1] / 1e6 + "ms/tick " + Backends.of(s.level).stats(s.level));
            s.done(test);
        });
        });
    }
}
