package com.gaodynasty.gdynworld.internal.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionSerializer;
import net.minecraft.server.packs.metadata.pack.PackMetadataSection;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.world.flag.FeatureFlagSet;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 内存包：内容按需要现生成（客户端资源包放脚本物品、方块的模型和贴图；服务端数据包放附魔、伤害类型的空位）。
 * 必选、放最上面、不在包界面里显示。
 */
public final class MemoryPack implements PackResources {
    private final PackLocationInfo location;
    private final PackType type;
    private final Supplier<Map<ResourceLocation, byte[]>> content;

    private MemoryPack(PackLocationInfo location, PackType type, Supplier<Map<ResourceLocation, byte[]>> content) {
        this.location = location;
        this.type = type;
        this.content = content;
    }

    /** 建一个（{@code AddPackFindersEvent} 里 {@code addRepositorySource(add -> add.accept(MemoryPack.pack(...)))}）。 */
    public static Pack pack(String id, String title, PackType type, Supplier<Map<ResourceLocation, byte[]>> content) {
        PackLocationInfo location = new PackLocationInfo(id, Component.literal(title), PackSource.BUILT_IN, Optional.empty());
        Pack.ResourcesSupplier supplier = new Pack.ResourcesSupplier() {
            @Override
            public PackResources openPrimary(PackLocationInfo info) {
                return new MemoryPack(info, type, content);
            }

            @Override
            public PackResources openFull(PackLocationInfo info, Pack.Metadata metadata) {
                return new MemoryPack(info, type, content);
            }
        };
        Pack.Metadata meta = new Pack.Metadata(Component.literal(title),
                net.minecraft.server.packs.repository.PackCompatibility.COMPATIBLE, FeatureFlagSet.of(), List.of(), true);
        return new Pack(location, supplier, meta, new net.minecraft.server.packs.PackSelectionConfig(true, Pack.Position.TOP, true));
    }

    @Nullable
    @Override
    public IoSupplier<InputStream> getRootResource(String... elements) {
        return null;
    }

    @Nullable
    @Override
    public IoSupplier<InputStream> getResource(PackType type, ResourceLocation location) {
        if (type != this.type) {
            return null;
        }
        byte[] data = content.get().get(location);
        return data != null ? () -> new ByteArrayInputStream(data) : null;
    }

    @Override
    public void listResources(PackType type, String namespace, String path, ResourceOutput output) {
        if (type != this.type || !namespace.equals(GdynWorld.MOD_ID)) {
            return;
        }
        String prefix = path.endsWith("/") ? path : path + "/";
        for (Map.Entry<ResourceLocation, byte[]> e : content.get().entrySet()) {
            if (e.getKey().getPath().startsWith(prefix)) {
                byte[] data = e.getValue();
                output.accept(e.getKey(), () -> new ByteArrayInputStream(data));
            }
        }
    }

    @Override
    public Set<String> getNamespaces(PackType type) {
        return type == this.type ? Set.of(GdynWorld.MOD_ID) : Set.of();
    }

    @Nullable
    @Override
    @SuppressWarnings("unchecked")
    public <T> T getMetadataSection(MetadataSectionSerializer<T> deserializer) {
        if (deserializer == PackMetadataSection.TYPE) {
            return (T) new PackMetadataSection(location.title(), SharedConstants.getCurrentVersion().getPackVersion(type), Optional.empty());
        }
        return null;
    }

    @Override
    public PackLocationInfo location() {
        return location;
    }

    @Override
    public void close() {}
}
