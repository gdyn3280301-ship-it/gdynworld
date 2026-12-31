package core.kit;

import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Cache successful parsing only. Lookup stays live across registry reloads. Unknown IDs give air. */
public final class Ids {
    private Ids() {}
    private static final ConcurrentHashMap<String, ResourceLocation> NAMES = new ConcurrentHashMap<>();

    public static ResourceLocation parse(String name) {
        if (name == null || name.isEmpty()) return null;
        ResourceLocation key = NAMES.get(name);
        if (key != null) return key;
        key = ResourceLocation.tryParse(name);
        if (key != null && NAMES.size() < 2048) NAMES.putIfAbsent(name, key);
        return key;
    }

    public static Item item(String name) { return item(parse(name)); }
    public static Item item(ResourceLocation key) {
        return key == null ? Items.AIR : BuiltInRegistries.ITEM.get(key);
    }
    public static Block block(String name) { return block(parse(name)); }
    public static Block block(ResourceLocation key) {
        return key == null ? Blocks.AIR : BuiltInRegistries.BLOCK.get(key);
    }
}
