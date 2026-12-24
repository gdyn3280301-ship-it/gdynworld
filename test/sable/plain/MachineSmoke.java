package com.gaodynasty.gdynworld.crystaltest;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;

import java.util.UUID;

/** 刚体脚本、车、座位、方块摩擦和各种机器，用的就是示例包里的脚本。每个测试一条自己的路，地板在 y = 150。 */
@GameTestHolder("gdynworld_crystal_test")
@PrefixGameTestTemplate(false)
public final class MachineSmoke {
    private static final int FLOOR = 150;
    private static final String FOLDER = "local:demo/machines/";

    static final class Owner extends RuleScript {}

    private static final class Road {
        final GameTestHelper test;
        final ServerLevel level;
        final int cx, long_;
        final double x, z;
        final Owner owner = new Owner();

        Road(GameTestHelper test, int slot, int chunks) {
            this.test = test;
            level = test.getLevel();
            cx = 100 + slot * 4;
            long_ = chunks;
            x = cx * 16 + 8;
            z = 40 * 16 + 8;
            for (int c = 0; c < chunks; c++) {
                level.setChunkForced(cx, 40 + c, true);
                level.getChunk(cx, 40 + c);
            }
            // 上一轮没过的会留在存档里
            for (var b : Bodies.near(level, new Vec3(x, FLOOR, z + chunks * 8), chunks * 8 + 20)) if (b.tag().startsWith(FOLDER) && Math.abs(b.position().x - x) < 30) b.close();
            floor(0, chunks * 16, Blocks.STONE.defaultBlockState());
        }

        void floor(int from, int to, BlockState s) {
            for (int i = 0; i < 16; i++) for (int j = from; j < to; j++) level.setBlock(new BlockPos(cx * 16 + i, FLOOR, 640 + j), s, 2);
        }

        RigidBody make(String script, double up) {
            return Bodies.assemble(level, FOLDER + script, new Vec3(x, FLOOR + 1 + up, z), new Quaterniond());
        }

        void done(RigidBody... bodies) {
            for (var b : bodies) b.close();
            owner.engineCloseOwned();
            for (int c = 0; c < long_; c++) level.setChunkForced(cx, 40 + c, false);
            test.succeed();
        }
    }

    private static void ready(GameTestHelper test, int slot, int chunks, java.util.function.Consumer<Road> then) {
        var r = new Road(test, slot, chunks);
        wait(test, 400, () -> {
            for (int c = 0; c < chunks; c++) if (!r.level.isPositionEntityTicking(new BlockPos(r.cx * 16, FLOOR, 640 + c * 16))) return false;
            try {
                ScriptRuntime.planBody(FOLDER + "DemoCar", o -> {});
                return true;
            } catch (IllegalArgumentException e) {
                return false;   // 脚本还在编
            }
        }, "Chunk or scripts never ready", () -> then.accept(r));
    }

    private static void wait(GameTestHelper test, int left, java.util.function.BooleanSupplier ok, String what, Runnable then) {
        if (ok.getAsBoolean()) {
            then.run();
            return;
        }
        test.assertTrue(left > 0, what);
        test.runAfterDelay(1, () -> wait(test, left - 1, ok, what, then));
    }

    private static void near(GameTestHelper test, double a, double b, double eps, String what) {
        System.out.println("MACHINE_SMOKE " + what + " " + a + " expected " + b);
        test.assertTrue(Math.abs(a - b) <= eps, what + ": " + a + " expected " + b);
    }

    private static void over(GameTestHelper test, double a, double min, String what) {
        System.out.println("MACHINE_SMOKE " + what + " " + a + " over " + min);
        test.assertTrue(a > min, what + ": " + a + " not over " + min);
    }

    private static ServerPlayer fake(Road r, int n) {
        // FakePlayer 写死了骑不上东西：用真的玩家对象，只借它的假连接
        var profile = new com.mojang.authlib.GameProfile(new UUID(77, n), "smoke" + n);
        var p = new ServerPlayer(r.level.getServer(), r.level, profile, net.minecraft.server.level.ClientInformation.createDefault());
        p.connection = FakePlayerFactory.get(r.level, profile).connection;
        p.setPos(r.x + 2, FLOOR + 1, r.z);
        return p;
    }

    private static void touch(RigidBody b, ServerPlayer p) {
        ((BodyBase) b).touch(new RigidBody.Touch(b, "", p, b.position(), false));
    }

    private static double up(RigidBody b) {
        return b.pose().rotate(new Vec3(0, 1, 0)).y;
    }

    private static Vec3 inside(RigidBody car, RigidBody part) {
        return car.pose().local(part.position());
    }

    private static RigidBody[] doors(RigidBody car) {
        return Bodies.near(car.level(), car.center(), 4).stream().filter(b -> b != car && b.tag().equals(car.tag())).toArray(RigidBody[]::new);
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 1200)
    public static void carDrives(GameTestHelper test) {
        ready(test, 0, 12, r -> {
        var car = r.make("DemoCar", 0.9);
        var p = fake(r, 1);
        test.runAfterDelay(60, () -> {
            near(test, car.position().y, FLOOR + 1 + 0.68, 0.12, "car rest height");
            test.assertTrue(car.asleep(), "Parked car stays awake");
            var doors = doors(car);
            test.assertTrue(doors.length == 2, "Doors " + doors.length);
            // 摘下脚本再挂上，和重载一样：门还是原来的，轮子接着撑着
            ScriptRuntime.bodyGone((BodyBase) car);
            ScriptRuntime.bodyJoined((BodyBase) car);
            test.runAfterDelay(20, () -> {
                near(test, car.position().y, FLOOR + 1 + 0.68, 0.12, "car height after reload");
                test.assertTrue(doors(car).length == 2 && doors[0].active() && Joints.between(car, doors[0]) != null, "Doors changed on reload");
                touch(car, p);
                test.assertTrue(Seats.of(p) == car, "Did not sit");
                p.zza = 1;
                double z0 = car.position().z;
                test.runAfterDelay(80, () -> {
                    over(test, car.velocity().z, 12, "speed after 4 s");
                    over(test, up(car), 0.98, "level while driving");
                    near(test, car.position().x, r.x, 0.6, "drives straight");
                    test.assertTrue(p.position().distanceTo(car.position()) < 1.5, "Driver left behind " + p.position() + " " + car.position());
                    for (var d : doors) near(test, Math.abs(inside(car, d).x), 0.8, 0.05, "shut door");
                    p.zza = -1;
                    double at = car.position().z, v = car.velocity().z;
                    wait(test, 100, () -> car.velocity().z < 0.8, "Brakes do not stop it", () -> {
                        System.out.println("MACHINE_SMOKE brake from " + v + " in " + (car.position().z - at) + " blocks, drove " + (at - z0));
                        test.assertTrue(car.position().z - at < v * v / 10 + 4, "Braking distance");
                        p.zza = 0;
                        p.stopRiding();
                        test.runAfterDelay(10, () -> {
                            touch(doors[0], p);
                            test.runAfterDelay(20, () -> {
                                double out = Math.abs(inside(car, doors[0]).x);
                                over(test, out, 1.1, "opened door sticks out");
                                car.close();
                                test.assertTrue(!doors[0].active() && !doors[1].active(), "Doors outlived the car");
                                r.done();
                            });
                        });
                    });
                });
            });
        });
        });
    }

    /** 开锁不推的门自己甩、急转弯甩尾、撞墙把门撞掉。 */
    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 1200)
    public static void carCrash(GameTestHelper test) {
        ready(test, 1, 5, r -> {
        for (int i = 0; i < 16; i++) for (int j = 1; j <= 5; j++) r.level.setBlock(new BlockPos(r.cx * 16 + i, FLOOR + j, 640 + 60), Blocks.AIR.defaultBlockState(), 2);
        for (int i = 0; i < 16; i++) for (int j = 1; j <= 5; j++) r.level.setBlock(new BlockPos(r.cx * 16 + i, FLOOR + j, 640 + 24), Blocks.OBSIDIAN.defaultBlockState(), 2);
        var car = r.make("DemoCar", 0.9);
        var p = fake(r, 2);
        test.runAfterDelay(50, () -> {
            var doors = doors(car);
            touch(doors[0], p);   // 开着门撞墙，27 格/秒
            test.runAfterDelay(30, () -> {
                double open = Math.abs(inside(car, doors[0]).x);
                over(test, open, 1.1, "door open while parked");
                car.velocity(new Vec3(0, 0, 32), Vec3.ZERO);
                for (var d : doors) d.velocity(new Vec3(0, 0, 32), Vec3.ZERO);
                test.runAfterDelay(80, () -> {
                    int on = 0;
                    for (var d : doors) if (Joints.between(car, d) != null) on++;
                    System.out.println("MACHINE_SMOKE after crash: doors on " + on + ", car at " + (car.position().z - 640) + " up " + up(car) + " doors " + inside(car, doors[0]) + " " + inside(car, doors[1]));
                    test.assertTrue(car.position().z < 640 + 24 && car.position().y < FLOOR + 6, "Went through the wall");
                    test.assertTrue(on < 2, "Both doors survived a wall at 115 km/h");
                    var off = Joints.between(car, doors[0]) == null ? doors[0] : doors[1];
                    car.close();
                    test.assertTrue(off.active(), "Broken door vanished with the car");
                    r.done(doors);
                });
            });
        });
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 900)
    public static void surfaces(GameTestHelper test) {
        ready(test, 2, 4, r -> {
        for (int i = 0; i < 16; i++) for (int j = 0; j < 64; j++) {
            var s = i < 4 ? Blocks.STONE : i < 8 ? Blocks.ICE : i < 12 ? Blocks.OAK_PLANKS : Blocks.SLIME_BLOCK;
            r.level.setBlock(new BlockPos(r.cx * 16 + i, FLOOR, 640 + j), s.defaultBlockState(), 2);
        }
        var rule = Bodies.surface(r.owner, Blocks.OAK_PLANKS, 0.2, 0);
        RigidBody[] all = new RigidBody[4];
        for (int i = 0; i < 4; i++) all[i] = Bodies.create(r.owner, r.level, Colliders.box(1, 0.5, 1)).at(new Vec3(r.cx * 16 + 2 + i * 4, FLOOR + 1.26 + (i == 3 ? 3 : 0), 645)).spawn();
        test.runAfterDelay(10, () -> {
            for (int i = 0; i < 3; i++) all[i].velocity(new Vec3(0, 0, 8), Vec3.ZERO);
            double[] top = {0};
            int[] left = {70};
            // 一刻登记一次：在回调里一次登记很多会撑坏测试框架正在遍历的表
            wait(test, 80, () -> {
                if (all[3].velocity().y > 0) top[0] = Math.max(top[0], all[3].position().y - FLOOR - 1.25);
                return --left[0] <= 0;
            }, "", () -> {
                double stone = all[0].position().z - 645, ice = all[1].position().z - 645, wood = all[2].position().z - 645;
                double g = 19.62, half = 8 * 8 / 2.0;
                // 刚体自己 0.6，和地面的取几何平均
                near(test, stone, half / (0.6 * g), 0.5, "stone slide");
                over(test, ice, 10, "ice slide");
                over(test, wood, stone * 1.4, "script surface slide");
                over(test, top[0], 0.4, "slime bounce");
                rule.close();
                r.done();
            });
        });
        });
    }

    @GameTest(templateNamespace = "minecraft", template = "bastion/blocks/air", timeoutTicks = 900)
    public static void machines(GameTestHelper test) {
        ready(test, 3, 5, r -> {
        r.level.setBlock(BlockPos.containing(r.x, FLOOR, r.z), Blocks.STONE.defaultBlockState(), 2);
        var turntable = r.make("Turntable", 0);
        var gears = Bodies.assemble(r.level, FOLDER + "GearTrain", new Vec3(r.x, FLOOR + 1, r.z + 8), new Quaterniond());
        var lift = Bodies.assemble(r.level, FOLDER + "LiftPlatform", new Vec3(r.x, FLOOR + 1, r.z + 14), new Quaterniond());
        var swing = Bodies.assemble(r.level, FOLDER + "RopeSwing", new Vec3(r.x, FLOOR + 2, r.z + 20), new Quaterniond());
        var catapult = Bodies.assemble(r.level, FOLDER + "Catapult", new Vec3(r.x, FLOOR + 1, r.z + 30), new Quaterniond());
        var p = fake(r, 3);
        test.runAfterDelay(40, () -> {
            near(test, swing.position().y, FLOOR + 2, 0.05, "swing hangs");
            var load = Bodies.create(r.owner, r.level, Colliders.box(1, 1, 1)).at(lift.position().add(0, 1.1, 0)).spawn();
            touch(turntable, p);
            touch(gears, p);
            touch(lift, p);
            touch(catapult, p);
            touch(swing, p);
            p.zza = 1;
            Vec3 stone0 = catapult.position();
            test.runAfterDelay(60, () -> {
                var disc = other(turntable);
                near(test, Math.toDegrees(disc.spin().y), 45, 3, "turntable speed");
                RigidBody small = null, big = null;
                for (var b : Bodies.near(r.level, gears.position().add(0, 1.75, 0), 3)) if (b != gears) {
                    if (b.mass() == 1) small = b;
                    else if (b.mass() == 4) big = b;
                }
                near(test, Math.toDegrees(small.spin().z), 180, 8, "small gear");
                near(test, big.spin().z / small.spin().z, -1 / 3.0, 0.02, "gear ratio");
                over(test, Math.abs(swing.position().z - r.z - 20), 0.1, "swing pushed");
                near(test, turntable.position().y, FLOOR + 1, 0.02, "anchored base");
                p.stopRiding();
                test.runAfterDelay(60, () -> {
                    near(test, load.position().y, lift.position().y + 5 + 0.42 + 0.1 + 0.5, 0.25, "lifted crate");
                    var stones = Bodies.kept(r.level, FOLDER + "stone");
                    test.assertTrue(!stones.isEmpty(), "No stone");
                    over(test, stones.getFirst().position().distanceTo(stone0), 8, "stone thrown");
                    for (var b : stones) b.close();
                    // 拆掉一台，它的转子也没了
                    turntable.close();
                    test.assertTrue(!disc.active(), "Rotor outlived the base");
                    r.done(gears, lift, swing, catapult);
                });
            });
        });
        });
    }

    private static RigidBody other(RigidBody b) {
        for (var o : Bodies.near(b.level(), b.position(), 2)) if (o != b) return o;
        throw new IllegalStateException("Missing part of " + b.tag());
    }
}
