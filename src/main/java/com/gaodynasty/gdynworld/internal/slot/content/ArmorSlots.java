package com.gaodynasty.gdynworld.internal.slot.content;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.Map;

public final class ArmorSlots {
    public static final DeferredRegister<ArmorMaterial> REGISTER = DeferredRegister.create(Registries.ARMOR_MATERIAL, GdynWorld.MOD_ID);
    public static final SlotPool<ArmorMaterial> POOL = SlotPool.create(REGISTER, "armor_material", "armor_material_", 32, ArmorSlots::placeholder);
    private static final Map<Integer, List<ArmorMaterial.Layer>> TEXTURES = new java.util.HashMap<>();
    private static final Map<Integer, Map<ArmorItem.Type, Integer>> DEFENSE = new java.util.HashMap<>();
    private static volatile Map<String, ArmorMaterial> resolved = Map.of();

    private ArmorSlots() {}

    private static ArmorMaterial placeholder(int index) {
        List<ArmorMaterial.Layer> layers = new java.util.concurrent.CopyOnWriteArrayList<>();
        Map<ArmorItem.Type, Integer> defense = new java.util.concurrent.ConcurrentHashMap<>();
        TEXTURES.put(index, layers);
        DEFENSE.put(index, defense);
        return new ArmorMaterial(defense, 0, SoundEvents.ARMOR_EQUIP_IRON, () -> Ingredient.EMPTY, layers, 0, 0);
    }

    /** 穿在身上的贴图 ID：外置的按文件路径（{@code gdynworld:script/路径}），和占的哪个空位无关，换世界不用重载资源。 */
    public static ResourceLocation textureId(String ref) {
        return com.gaodynasty.gdynworld.internal.pack.Packs.externalRef(ref) ? ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "script/" + com.gaodynasty.gdynworld.internal.pack.Packs.refKey(ref))
                : ResourceLocation.parse(ref);
    }

    public static void refresh() {
        var materials = new java.util.HashMap<String, ArmorMaterial>();
        for (int i = 0; i < POOL.size(); i++) {
            CompoundTag row = AdditionalSlots.data(AdditionalSlots.Kind.ARMOR, i);
            var defense = DEFENSE.get(i);
            var layers = TEXTURES.get(i);
            if (defense == null || layers == null) {
                continue;
            }
            defense.clear();
            layers.clear();
            if (!row.contains("id")) {
                continue;
            }
            for (ArmorItem.Type type : ArmorItem.Type.values()) {
                defense.put(type, row.getInt(type.getName()));
            }
            var textures = row.getList("layers", net.minecraft.nbt.Tag.TAG_STRING);
            for (int layer = 0; layer < textures.size(); layer++) {
                layers.add(new ArmorMaterial.Layer(textureId(textures.getString(layer))));
            }
            materials.put(row.getString("id"), new ArmorMaterial(Map.copyOf(defense), 0, SoundEvents.ARMOR_EQUIP_IRON,
                    () -> Ingredient.EMPTY, List.copyOf(layers), row.getFloat("toughness"), row.getFloat("knockback")));
        }
        resolved = Map.copyOf(materials);
    }

    static ArmorMaterial resolved(String id) { return resolved.get(id); }
}
