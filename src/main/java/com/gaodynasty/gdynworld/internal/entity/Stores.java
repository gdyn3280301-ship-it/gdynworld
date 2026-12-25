package com.gaodynasty.gdynworld.internal.entity;

import com.mojang.logging.LogUtils;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.EntityCapability;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/** 漏斗会去拿的实体：掉落物、运输矿车这类容器，还有别的模组登记过「可以自动存取」的种类。 */
public final class Stores {
    /** 哪些种类登记过。读不到就都算，照原版逐个问。 */
    private static final @Nullable Map<EntityType<?>, ?> REGISTERED = registered();

    private Stores() {}

    @SuppressWarnings("unchecked")
    private static @Nullable Map<EntityType<?>, ?> registered() {
        try {
            var f = EntityCapability.class.getDeclaredField("providers");
            f.setAccessible(true);
            return (Map<EntityType<?>, ?>) f.get(Capabilities.ItemHandler.ENTITY_AUTOMATION);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LogUtils.getLogger().warn("Hoppers look at every entity as vanilla does", e);
            return null;
        }
    }

    public static boolean counts(Object entity) {
        return entity instanceof ItemEntity || entity instanceof Container || REGISTERED == null || entity instanceof Entity e && REGISTERED.containsKey(e.getType());
    }
}
