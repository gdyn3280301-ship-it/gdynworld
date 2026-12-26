package render;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.*;
import com.gaodynasty.gdynworld.internal.client.fx.EntityBatch;
import com.gaodynasty.gdynworld.internal.client.fx.StreamBuffer;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.npc.*;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.*;
import net.minecraft.world.item.armortrim.*;
import net.minecraft.world.level.block.Blocks;

import static com.gaodynasty.gdynworld.api.script.Co.await;
import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 生物合着画、顶点快速上传：样子和原版一样，人多时更快。 */
public class BatchTest extends ScriptTest {
    private static void set(boolean on) {
        GdynClientConfig.setEntityBatching(on);
        GdynClientConfig.setStreamUploads(on);
    }

    /** 衣服、纹饰、附魔光、半透明、名字、告示牌、旗帜都有的一群，不动，开关各拍一张比。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 4000)
    @Coroutine
    public void same(TestSite t) {
        if (t.eye() == null) return;
        own(() -> set(true));
        t.level().setDayTime(6000);
        crowd(t, 3);
        // 测试截图时藏着界面，名字跟着不画，这里要它画
        java.util.function.Consumer<net.neoforged.neoforge.client.event.RenderNameTagEvent> names = e -> {
            if (e.getEntity().hasCustomName()) e.setCanRender(net.neoforged.neoforge.common.util.TriState.TRUE);
        };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderNameTagEvent.class, names);
        own(() -> net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(names));
        sleep(200);   // 血条淡出
        // 固定客户端动画相位。附魔光单独按墙钟推进，仅冻结世界刻仍会改变像素。
        var mc = net.minecraft.client.Minecraft.getInstance();
        var restore = mc.submit(() -> {
            var clock = mc.level.tickRateManager();
            var glint = mc.options.glintSpeed();
            boolean frozen = clock.isFrozen();
            double speed = glint.get();
            clock.setFrozen(true);
            glint.set(0.0);
            return (Runnable) () -> {
                glint.set(speed);
                clock.setFrozen(frozen);
            };
        }).join();
        own(() -> mc.submit(restore).join());
        for (String name : new String[]{"a warm up", "off", "off again", "on"}) {
            set(name.equals("on"));
            sleep(3);
            t.shot(name + ", signs", t.at(0, 2.2, -5.2), t.at(0, 1.4, -9));
            t.shot(name, t.at(0, 7, 5), t.at(0, 0.6, -3));
        }
        t.note("texture changes, draws", java.util.Arrays.toString(EntityBatch.stats()));
        t.note("uploads, waits", java.util.Arrays.toString(StreamBuffer.stats()));
        double noise = differ(t, "off", "off again");
        t.note("differs by itself", noise);
        t.expect("fewer draws", EntityBatch.stats()[1]).below(EntityBatch.stats()[0] / 2.0);
        t.expect("pixels that differ", differ(t, "off", "on")).below(noise + 0.001);
        t.expect("signs that differ", differ(t, "off, signs", "on, signs")).below(differ(t, "off, signs", "off again, signs") + 0.001);
    }

    private void crowd(TestSite t, int copies) {
        var trims = t.level().registryAccess();
        Holder<TrimMaterial> gold = trims.lookupOrThrow(Registries.TRIM_MATERIAL).getOrThrow(TrimMaterials.GOLD), red = trims.lookupOrThrow(Registries.TRIM_MATERIAL).getOrThrow(TrimMaterials.REDSTONE);
        Holder<TrimPattern> coast = trims.lookupOrThrow(Registries.TRIM_PATTERN).getOrThrow(TrimPatterns.COAST);
        var kinds = new VillagerType[]{VillagerType.DESERT, VillagerType.PLAINS, VillagerType.SNOW};
        var jobs = new VillagerProfession[]{VillagerProfession.FARMER, VillagerProfession.LIBRARIAN, VillagerProfession.CLERIC, VillagerProfession.ARMORER};
        for (int i = 0; i < 4 * copies; i++) {
            Villager v = still(t, EntityType.VILLAGER, i);
            v.setVillagerData(new VillagerData(kinds[i % 3], jobs[i % 4], 1 + i % 5));
            if (i % 2 == 0) {
                v.setCustomName(Component.literal("Villager " + i));
                v.setCustomNameVisible(true);
            }
        }
        for (int i = 0; i < 4 * copies; i++) {
            LivingEntity z = i % 2 == 0 ? still(t, EntityType.HUSK, 4 * copies + i) : still(t, EntityType.STRAY, 4 * copies + i);
            ItemStack chest = new ItemStack(i % 3 == 0 ? Items.DIAMOND_CHESTPLATE : Items.IRON_CHESTPLATE), head = new ItemStack(i % 3 == 1 ? Items.DIAMOND_HELMET : Items.IRON_HELMET), legs = new ItemStack(Items.LEATHER_LEGGINGS);
            chest.set(DataComponents.TRIM, new ArmorTrim(gold, coast));
            head.set(DataComponents.TRIM, new ArmorTrim(red, coast));
            if (i % 4 == 0) chest.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            z.setItemSlot(EquipmentSlot.CHEST, chest);
            z.setItemSlot(EquipmentSlot.HEAD, head);
            z.setItemSlot(EquipmentSlot.LEGS, legs);
            z.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(i % 2 == 0 ? Items.SHIELD : Items.IRON_SWORD));
        }
        for (int i = 0; i < 2 * copies; i++) {
            Slime s = still(t, EntityType.SLIME, 8 * copies + i);
            s.setSize(2, true);
        }
        for (int i = 0; i < 2 * copies; i++) {
            if (i % 2 == 0) still(t, EntityType.SHEEP, 10 * copies + i);
            else still(t, EntityType.SPIDER, 10 * copies + i);
        }
        for (int i = 0; i < 8; i++) {
            t.set(-8 + i * 2, 1, -9, Blocks.OAK_SIGN.defaultBlockState());
            if (t.level().getBlockEntity(t.block(-8 + i * 2, 1, -9)) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign) {
                int n = i;
                sign.updateText(x -> x.setMessage(1, Component.literal("Sign " + n)), true);
            }
            t.set(-7 + i * 2, 1, -9, (i % 2 == 0 ? Blocks.RED_BANNER : Blocks.BLUE_BANNER).defaultBlockState());
        }
    }

    private static <T extends Mob> T still(TestSite t, EntityType<T> type, int i) {
        T m = t.spawn(type, i % 9 * 1.8 - 7, 1, i / 9 * 1.7 - 6);
        m.setNoAi(true);
        m.setSilent(true);
        m.setYRot(0);
        m.setYHeadRot(0);
        m.setYBodyRot(0);
        return m;
    }

    /** 明显不一样的像素占多少。 */
    private static double differ(TestSite t, String a, String b) {
        try {
            var p = javax.imageio.ImageIO.read(t.image(a).toFile());
            var q = javax.imageio.ImageIO.read(t.image(b).toFile());
            int n = 0;
            for (int y = 0; y < p.getHeight(); y++) for (int x = 0; x < p.getWidth(); x++) {
                int c = p.getRGB(x, y), d = q.getRGB(x, y);
                if (Math.abs((c >> 16 & 255) - (d >> 16 & 255)) + Math.abs((c >> 8 & 255) - (d >> 8 & 255)) + Math.abs((c & 255) - (d & 255)) > 24) n++;
            }
            return n / (double) (p.getWidth() * p.getHeight());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** 长声音最多能同时响几个。 */
    @Test
    public void channels(TestSite t) {
        if (t.eye() == null) return;
        String all = net.minecraft.client.Minecraft.getInstance().getSoundManager().getDebugString();
        t.note("sounds", all);
        t.expect("long sounds at once", Integer.parseInt(all.substring(all.lastIndexOf('/') + 1).trim())).above(8);
    }

    /** 两百多只生物的帧耗时，两项分别来回开关。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 5000)
    @Coroutine
    public void speed(TestSite t) {
        if (!t.benching() || t.eye() == null) return;
        own(() -> set(true));
        crowd(t, 20);
        sleep(80);
        set(true);
        await(t.compare("together", t.at(0, 7, 16), t.at(0, 0, 0), 6, GdynClientConfig::setEntityBatching));
        set(true);
        await(t.compare("stream", t.at(0, 7, 16), t.at(0, 0, 0), 6, GdynClientConfig::setStreamUploads));
    }

    /** 平时的界面（快捷栏、血条、准星、我们自己的）一帧占多少：「开」是显示着。 */
    @Test(sizeX = 24, sizeZ = 24, timeout = 3000)
    @Coroutine
    public void hud(TestSite t) {
        if (!t.benching() || t.eye() == null) return;
        boolean[] shown = {false};
        java.util.function.Consumer<net.neoforged.neoforge.client.event.RenderFrameEvent.Pre> hold = e -> net.minecraft.client.Minecraft.getInstance().options.hideGui = !shown[0];
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre.class, hold);
        own(() -> net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(hold));
        await(t.compare("interface", t.at(0, 4, 8), t.at(0, 0, 0), 6, on -> shown[0] = on));
    }
}
