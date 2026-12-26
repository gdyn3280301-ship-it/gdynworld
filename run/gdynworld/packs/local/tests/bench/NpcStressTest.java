package bench;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Go;
import com.gaodynasty.gdynworld.api.script.NpcSpawn;
import com.gaodynasty.gdynworld.api.script.Orders;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static com.gaodynasty.gdynworld.api.script.Co.await;
import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/**
 * 自定义 NPC 专项性能压测：
 * 1) patrol: 50 / 100 / 200 名 NPC 同时寻路巡逻（含障碍物）
 * 2) battle: 30v30 (60) / 60v60 (120) 红蓝阵营大规模混战（索敌 + 寻路 + 攻击 + 死亡重生）
 * 3) soak:   100 名混合 NPC 连续 2400 刻（2 分钟）耐力跑，每 400 刻采样 MSPT 与堆内存
 * 4) render: 客户端 --view --bench 渲染 100 名活动 NPC
 */
public class NpcStressTest extends ScriptTest {

    private static String stats(double[] ms) {
        double[] a = ms.clone();
        Arrays.sort(a);
        double sum = 0;
        for (double v : a) sum += v;
        return String.format("avg=%.2fms med=%.2fms p95=%.2fms p99=%.2fms max=%.2fms",
                sum / a.length, a[a.length / 2],
                a[(int) Math.min(a.length - 1, a.length * 0.95)],
                a[(int) Math.min(a.length - 1, a.length * 0.99)],
                a[a.length - 1]);
    }

    private static long heapMb() {
        Runtime rt = Runtime.getRuntime();
        return (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
    }

    private static void equip(GdynNpc n, boolean heavy) {
        n.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        if (heavy) {
            n.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            n.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            n.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
            n.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
        }
    }

    private static void obstacles(TestSite t) {
        // 建若干障碍墙，逼迫寻路真正绕路而不是走直线
        for (int i = -12; i <= 12; i += 8) {
            t.fill(i, 0, -6, i, 2, 6, Blocks.STONE_BRICKS.defaultBlockState());
            t.fill(i, 0, -1, i, 2, 1, Blocks.AIR.defaultBlockState()); // 留通道
        }
    }

    /** 压测 1：50 / 100 / 200 名 NPC 同时带障碍寻路移动。 */
    @Test(sizeX = 48, sizeZ = 48, timeout = 6000, values = {50, 100, 200})
    @Coroutine
    public void patrol(TestSite t, double count) {
        int n = (int) count;
        obstacles(t);
        Random r = new Random(101 + n);
        List<GdynNpc> npcs = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double x = (i % 10) * 3.5 - 15.75;
            double z = (i / 10) * 1.8 - (n / 10.0) * 0.9;
            GdynNpc npc = t.npc(NpcSpawn.at(t.level(), t.at(x, 0, z)).faction(DyeColor.BLUE));
            npcs.add(npc);
        }
        sleep(20);
        double[] ms = new double[400];
        for (int tick = 0; tick < 400; tick++) {
            if (tick % 80 == 0) {
                for (GdynNpc npc : npcs) {
                    if (!npc.isAlive()) continue;
                    Vec3 goal = t.at(r.nextDouble() * 34 - 17, 0, r.nextDouble() * 34 - 17);
                    Orders.order(npc, Go.runTo(goal, 1.5));
                }
            }
            long t0 = System.nanoTime();
            sleep(1);
            ms[tick] = (System.nanoTime() - t0) / 1e6;
        }
        int alive = 0;
        for (GdynNpc npc : npcs) if (npc.isAlive()) alive++;
        t.note("patrol_" + n, stats(ms) + ", alive=" + alive + "/" + n + ", heap=" + heapMb() + "MB");
        for (GdynNpc npc : npcs) npc.discard();
        sleep(5);
    }

    /** 压测 2：30v30 (60) 与 60v60 (120) 阵营大规模近战混战（阵亡自动补员，保持战场高压）。 */
    @Test(sizeX = 48, sizeZ = 48, timeout = 6000, values = {60, 120})
    @Coroutine
    public void battle(TestSite t, double total) {
        int each = (int) total / 2;
        Random r = new Random(202 + each);
        List<GdynNpc> red = new ArrayList<>(each), blue = new ArrayList<>(each);
        for (int i = 0; i < each; i++) {
            double z = (i % 15) * 1.8 - 12.6;
            double dx = (i / 15) * 2.0;
            GdynNpc a = t.npc(NpcSpawn.at(t.level(), t.at(-10 - dx, 0, z)).faction(DyeColor.RED));
            equip(a, true);
            red.add(a);
            GdynNpc b = t.npc(NpcSpawn.at(t.level(), t.at(10 + dx, 0, z)).faction(DyeColor.BLUE));
            equip(b, true);
            blue.add(b);
        }
        sleep(20);
        int respawns = 0;
        double[] ms = new double[500];
        for (int tick = 0; tick < 500; tick++) {
            if (tick % 40 == 0) {
                for (int i = 0; i < each; i++) {
                    if (!red.get(i).isAlive()) {
                        GdynNpc a = t.npc(NpcSpawn.at(t.level(), t.at(-14, 0, r.nextDouble() * 24 - 12)).faction(DyeColor.RED));
                        equip(a, true);
                        red.set(i, a);
                        respawns++;
                    }
                    if (!blue.get(i).isAlive()) {
                        GdynNpc b = t.npc(NpcSpawn.at(t.level(), t.at(14, 0, r.nextDouble() * 24 - 12)).faction(DyeColor.BLUE));
                        equip(b, true);
                        blue.set(i, b);
                        respawns++;
                    }
                }
            }
            long t0 = System.nanoTime();
            sleep(1);
            ms[tick] = (System.nanoTime() - t0) / 1e6;
        }
        t.note("battle_" + (each * 2), stats(ms) + ", respawns=" + respawns + ", heap=" + heapMb() + "MB");
        for (GdynNpc n : red) n.discard();
        for (GdynNpc n : blue) n.discard();
        sleep(5);
    }

    /** 压测 3：100 名混合 NPC（60 混战 + 40 巡逻）连续跑 2400 刻（2 分钟），分 6 段记录衰减与内存。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 12000)
    @Coroutine
    public void soak(TestSite t) {
        obstacles(t);
        Random r = new Random(303);
        int fighters = 30, walkers = 40;
        List<GdynNpc> red = new ArrayList<>(fighters), blue = new ArrayList<>(fighters), walk = new ArrayList<>(walkers);
        for (int i = 0; i < fighters; i++) {
            GdynNpc a = t.npc(NpcSpawn.at(t.level(), t.at(-15, 0, (i % 15) * 1.8 - 12.6)).faction(DyeColor.RED));
            equip(a, true);
            red.add(a);
            GdynNpc b = t.npc(NpcSpawn.at(t.level(), t.at(15, 0, (i % 15) * 1.8 - 12.6)).faction(DyeColor.BLUE));
            equip(b, true);
            blue.add(b);
        }
        for (int i = 0; i < walkers; i++) {
            walk.add(t.npc(NpcSpawn.at(t.level(), t.at((i % 8) * 4 - 14, 0, (i / 8) * 4 - 8)).faction(DyeColor.GREEN)));
        }
        sleep(40);
        int segLen = 400, segs = 6, respawns = 0;
        for (int s = 0; s < segs; s++) {
            double[] ms = new double[segLen];
            for (int tick = 0; tick < segLen; tick++) {
                if (tick % 80 == 0) {
                    for (GdynNpc w : walk) if (w.isAlive()) Orders.order(w, Go.runTo(t.at(r.nextDouble() * 40 - 20, 0, r.nextDouble() * 40 - 20), 1.5));
                }
                if (tick % 40 == 0) {
                    for (int i = 0; i < fighters; i++) {
                        if (!red.get(i).isAlive()) {
                            GdynNpc a = t.npc(NpcSpawn.at(t.level(), t.at(-18, 0, r.nextDouble() * 28 - 14)).faction(DyeColor.RED));
                            equip(a, true);
                            red.set(i, a);
                            respawns++;
                        }
                        if (!blue.get(i).isAlive()) {
                            GdynNpc b = t.npc(NpcSpawn.at(t.level(), t.at(18, 0, r.nextDouble() * 28 - 14)).faction(DyeColor.BLUE));
                            equip(b, true);
                            blue.set(i, b);
                            respawns++;
                        }
                    }
                }
                long t0 = System.nanoTime();
                sleep(1);
                ms[tick] = (System.nanoTime() - t0) / 1e6;
            }
            t.note("soak_seg_" + (s + 1), stats(ms) + ", respawns=" + respawns + ", heap=" + heapMb() + "MB");
        }
        for (GdynNpc n : red) n.discard();
        for (GdynNpc n : blue) n.discard();
        for (GdynNpc n : walk) n.discard();
        sleep(5);
    }

    /** 压测 4：客户端视野内 100 名活动 NPC 渲染与帧时间（需 --view --bench）。 */
    @Test(sizeX = 48, sizeZ = 48, timeout = 4000)
    @Coroutine
    public void render100(TestSite t) {
        if (!t.benching() || t.eye() == null) return;
        Random r = new Random(404);
        List<GdynNpc> npcs = new ArrayList<>(100);
        for (int i = 0; i < 100; i++) {
            GdynNpc n = t.npc(NpcSpawn.at(t.level(), t.at((i % 10) * 2.5 - 11.25, 0, (i / 10) * 2.5 - 11.25))
                    .faction(i < 50 ? DyeColor.RED : DyeColor.BLUE));
            equip(n, i % 2 == 0);
            npcs.add(n);
        }
        sleep(40);
        await(t.bench("npc_render_100", t.at(18, 12, 18), t.at(0, 1, 0), 6));
        for (GdynNpc n : npcs) n.discard();
        sleep(5);
    }
}
