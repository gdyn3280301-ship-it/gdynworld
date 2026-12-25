package render;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.fx.ItemBatch;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.math.Transformation;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 物品合批：和原版画的比样子，再比一地掉落物的帧耗时。 */
public class ItemsTest extends ScriptTest {
    static final Item[] KINDS = {Items.DIAMOND_SWORD, Items.COBBLESTONE, Items.APPLE, Items.OAK_STAIRS, Items.IRON_INGOT, Items.GRASS_BLOCK, Items.STICK, Items.SPRUCE_LEAVES};

    static void batching(boolean on) {
        Minecraft.getInstance().submit(() -> GdynClientConfig.setItemBatching(on)).join();
    }

    static String stats() {
        return Minecraft.getInstance().submit(ItemBatch::stats).join();
    }

    /** 不动的展示实体：开和关应该一个像素都不差。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 2000)
    @Coroutine
    public void same(TestSite t) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);   // 上次中途退出时可能还开着
        t.level().setDayTime(9000);
        t.floor(Blocks.STONE.defaultBlockState());
        t.set(6, 1, 6, Blocks.GLOWSTONE.defaultBlockState());
        List<ItemStack> row = new ArrayList<>();
        for (Item i : KINDS) row.add(new ItemStack(i));
        var red = new ItemStack(Items.LEATHER_CHESTPLATE);
        red.set(DataComponents.DYED_COLOR, new DyedItemColor(0xC03030, false));
        var blue = red.copy();
        blue.set(DataComponents.DYED_COLOR, new DyedItemColor(0x3050C0, false));
        var shiny = new ItemStack(Items.DIAMOND_PICKAXE);
        shiny.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        for (var s : List.of(red, blue, shiny, new ItemStack(Items.PIG_SPAWN_EGG), new ItemStack(Items.BLUE_STAINED_GLASS), new ItemStack(Items.SLIME_BLOCK),
                new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.TRIDENT), new ItemStack(Items.POTION), new ItemStack(Items.CLOCK), new ItemStack(Items.MAGMA_BLOCK), new ItemStack(Items.LANTERN))) row.add(s);
        var contexts = new ItemDisplayContext[]{ItemDisplayContext.GROUND, ItemDisplayContext.FIXED, ItemDisplayContext.THIRD_PERSON_LEFT_HAND, ItemDisplayContext.HEAD, ItemDisplayContext.NONE};
        for (int k = 0; k < row.size(); k++) for (int n = 0; n < 10; n++) {
            var d = t.spawn(EntityType.ITEM_DISPLAY, k * 1.4 - 13, 1.5 + n % 5 * 1.1, n / 5 * 9 - 4);
            var tag = d.saveWithoutId(new CompoundTag());
            tag.put("item", row.get(k).save(t.level().registryAccess()));
            tag.putString("item_display", contexts[n % 5].getSerializedName());
            tag.put("transformation", Transformation.EXTENDED_CODEC.encodeStart(NbtOps.INSTANCE, new Transformation(new Vector3f(), new Quaternionf().rotationXYZ(n * 0.4f, k * 0.5f + n, 0.2f),
                    n == 7 ? new Vector3f(-0.8f, 0.8f, 0.8f) : n == 8 ? new Vector3f(0.5f, 1.2f, 0.9f) : new Vector3f(0.8f), null)).getOrThrow());
            d.load(tag);
        }
        sleep(60);
        for (int on = 1; on >= 0; on--) {
            batching(on == 1);
            sleep(20);
            String n = on == 1 ? "on" : "off";
            t.note(n, stats());
            t.shot(n + " near", t.at(-6, 4, -13), t.at(-5, 3, 0));
            t.shot(n + " right", t.at(9, 4, -13), t.at(8, 3, 0));
            t.shot(n + " above", t.at(0, 16, -14), t.at(0, 2, 0));
        }
        batching(false);
    }

    @Test(sizeX = 60, sizeZ = 60, timeout = 6000)
    @Coroutine
    public void speed(TestSite t) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);   // 上次中途退出时可能还开着
        t.level().setDayTime(5000);
        t.floor(Blocks.STONE.defaultBlockState());
        List<Entity> all = new ArrayList<>();
        t.eye().teleportTo(t.at(0, 8, -24).x, t.at(0, 8, -24).y, t.at(0, 8, -24).z);
        for (int total : new int[]{0, 500, 2000}) {
            while (all.size() < total) {
                int i = all.size();
                Vec3 at = t.at((i * 37 % 200) / 5.0 - 20, 1.05, (i * 61 % 211) / 5.0 - 18);
                var e = new ItemEntity(t.level(), at.x, at.y, at.z, new ItemStack(KINDS[i % KINDS.length], i % 3 == 0 ? 1 : i % 3 == 1 ? Math.min(20, KINDS[i % KINDS.length].getDefaultMaxStackSize()) : Math.min(64, KINDS[i % KINDS.length].getDefaultMaxStackSize())), 0, 0, 0);
                e.setNeverPickUp();
                e.setNoGravity(true);
                t.level().addFreshEntity(e);
                all.add(e);
            }
            sleep(60);
            for (int on = 0; on < 2; on++) {
                batching(on == 1);
                sleep(20);
                String n = total + (on == 1 ? " batched" : " vanilla");
                t.shot(n, t.at(0, 8, -24), t.at(0, 0, -2));
                sleep(10);
                RenderTest.time(t, n, 4);
                if (on == 1) t.note(n + " stats", stats());
            }
        }
        all.forEach(Entity::discard);
        all.clear();
        for (int i = 0; i < 1000; i++) {
            Vec3 at = t.at((i * 37 % 200) / 10.0 - 10, 1.2, (i * 61 % 211) / 10.0 - 20);
            var e = new ExperienceOrb(t.level(), at.x, at.y, at.z, 1 + i % 60);
            e.setNoGravity(true);
            t.level().addFreshEntity(e);
            all.add(e);
        }
        sleep(20);
        for (int on = 0; on < 2; on++) {
            batching(on == 1);
            sleep(10);
            String n = "1000 orbs" + (on == 1 ? " batched" : " vanilla");
            t.shot(n, t.at(0, 8, -24), t.at(0, 0, -8));
            RenderTest.time(t, n, 3);
        }
        all.forEach(Entity::discard);
        batching(false);
    }
}
