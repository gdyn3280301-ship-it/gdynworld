package com.gaodynasty.gdynworld.internal.building;

import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

/**
 * 一种建筑：一个名称，一个蓝图(一个原版结构模板，与结构块相同的.nbt格式)和一个类别。世界上的例子是{@link BuildingInstance}。
 * <p>
 * 以下是建筑提供给 NPC 的约定。NPC 通过这些数值读取建筑信息。
 * <ul>
 * <li>{@code housing} 指可入住的 NPC 数量，入住期间 NPC 以存档数据的形式保存。</li>
 * <li>{@code storage} 指建筑物品栏的槽位数，接口与 NPC 背包相同。</li>
 * </ul>
 */
public record BuildingType(ResourceLocation id, String name, ResourceLocation structure, BuildingCategory category, Vec3i size,
                           int housing, int storage, int claimRadius, String purpose) {
    /** 用途分类（建造界面按它筛选）：housing 住房、production 生产、storage 仓储、military 军事、service 服务、general 其他。附属可以用自己的。 */
    public static final String GENERAL = "general";

    public BuildingType(ResourceLocation id, String name, ResourceLocation structure, BuildingCategory category, Vec3i size,
                        int housing, int storage, int claimRadius) {
        this(id, name, structure, category, size, housing, storage, claimRadius, GENERAL);
    }

    public BuildingType withPurpose(String newPurpose) {
        return new BuildingType(id, name, structure, category, size, housing, storage, claimRadius, newPurpose);
    }

    /** 默认领地包括建筑所在地的区块和周围一圈区块。 */
    public static final int DEFAULT_CLAIM = 1;
    public static final int MAX_CLAIM = 4;

    public BuildingType(ResourceLocation id, String name, ResourceLocation structure, BuildingCategory category, Vec3i size,
                        int housing, int storage) {
        this(id, name, structure, category, size, housing, storage, DEFAULT_CLAIM);
    }
    public static final int MAX_HOUSING = 64;
    public static final int MAX_STORAGE = 54;

    public BuildingType(ResourceLocation id, String name, ResourceLocation structure, BuildingCategory category, Vec3i size) {
        this(id, name, structure, category, size, 0, 0, DEFAULT_CLAIM);
    }

    /** 内置类型优先显示语言键 {@code building.<ns>.<path>} 对应的文本，缺少时使用已保存的名称。 */
    public net.minecraft.network.chat.Component displayName() {
        return net.minecraft.network.chat.Component.translatableWithFallback("building." + id.getNamespace() + "." + id.getPath(), name);
    }

    public BuildingType withSize(Vec3i newSize) {
        return new BuildingType(id, name, structure, category, newSize, housing, storage, claimRadius, purpose);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, BuildingType> STREAM_CODEC = StreamCodec.of(
            (buf, t) -> {
                buf.writeResourceLocation(t.id);
                buf.writeUtf(t.name, 64);
                buf.writeResourceLocation(t.structure);
                buf.writeVarInt(t.category.ordinal());
                buf.writeVarInt(t.size.getX());
                buf.writeVarInt(t.size.getY());
                buf.writeVarInt(t.size.getZ());
                buf.writeVarInt(t.housing);
                buf.writeVarInt(t.storage);
                buf.writeVarInt(t.claimRadius);
                buf.writeUtf(t.purpose, 64);
            },
            buf -> new BuildingType(buf.readResourceLocation(), buf.readUtf(64), buf.readResourceLocation(),
                    BuildingCategory.byId(buf.readVarInt()), new Vec3i(buf.readVarInt(), buf.readVarInt(), buf.readVarInt()),
                    Math.min(buf.readVarInt(), MAX_HOUSING), Math.min(buf.readVarInt(), MAX_STORAGE), Math.min(buf.readVarInt(), MAX_CLAIM), buf.readUtf(64)));

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", id.toString());
        tag.putString("Name", name);
        tag.putString("Structure", structure.toString());
        tag.putInt("Category", category.ordinal());
        tag.putIntArray("Size", new int[] {size.getX(), size.getY(), size.getZ()});
        tag.putInt("Housing", housing);
        tag.putInt("Storage", storage);
        tag.putInt("Claim", claimRadius);
        tag.putString("Purpose", purpose);
        return tag;
    }

    public static BuildingType load(CompoundTag tag) {
        int[] s = tag.getIntArray("Size");
        return new BuildingType(ResourceLocation.parse(tag.getString("Id")), tag.getString("Name"),
                ResourceLocation.parse(tag.getString("Structure")), BuildingCategory.byId(tag.getInt("Category")),
                s.length == 3 ? new Vec3i(s[0], s[1], s[2]) : Vec3i.ZERO,
                Math.min(tag.getInt("Housing"), MAX_HOUSING), Math.min(tag.getInt("Storage"), MAX_STORAGE),
                tag.contains("Claim") ? Math.min(tag.getInt("Claim"), MAX_CLAIM) : DEFAULT_CLAIM,
                tag.contains("Purpose") ? tag.getString("Purpose") : GENERAL);
    }
}
