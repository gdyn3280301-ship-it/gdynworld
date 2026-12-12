package com.gaodynasty.gdynworld.internal.slot.attribute;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityAttributeModificationEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class AttributeSlots {
    public static final double LIMIT = 1_000_000_000;
    public static final DeferredRegister<Attribute> REGISTER = DeferredRegister.create(Registries.ATTRIBUTE, GdynWorld.MOD_ID);
    public static final SlotPool<Attribute> POOL = SlotPool.create(REGISTER, "attribute", "attribute_slot_", 64, SlotAttribute::new);

    private AttributeSlots() {}

    public static void addToEntities(EntityAttributeModificationEvent event) {
        for (var type : event.getTypes()) {
            for (var holder : POOL.holders()) {
                event.add(type, holder);
            }
        }
    }

    public static void bindExisting(MinecraftServer server) {
        for (var level : server.getAllLevels()) {
            for (var entity : level.getAllEntities()) {
                if (entity instanceof LivingEntity living) {
                    initialize(living);
                }
            }
        }
    }

    @SubscribeEvent
    static void joined(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof LivingEntity living) {
            initialize(living);
        }
    }

    private static void initialize(LivingEntity entity) {
        for (String id : AdditionalSlots.ids(AdditionalSlots.Kind.ATTRIBUTE)) {
            int index = AdditionalSlots.index(AdditionalSlots.Kind.ATTRIBUTE, id);
            var holder = POOL.holder(index);
            double value = holder.value().getDefaultValue();
            if (value != 0 && entity.getAttributes().getSyncableAttributes().stream()
                    .noneMatch(instance -> instance.getAttribute().equals(holder))) {
                // The vanilla type template was built before the script supplied a default.
                var instance = entity.getAttribute(holder);
                if (instance != null) {
                    instance.setBaseValue(value);
                }
            }
        }
    }

    private static final class SlotAttribute extends RangedAttribute {
        private final int index;

        SlotAttribute(int index) {
            super("attribute.name.gdynworld.attribute_slot_" + index, 0, -LIMIT, LIMIT);
            this.index = index;
            setSyncable(true);
        }

        @Override
        public double getDefaultValue() {
            return AdditionalSlots.data(AdditionalSlots.Kind.ATTRIBUTE, index).getDouble("base");
        }

        @Override
        public double sanitizeValue(double value) {
            var data = AdditionalSlots.data(AdditionalSlots.Kind.ATTRIBUTE, index);
            return !data.contains("id") ? super.sanitizeValue(value)
                    : net.minecraft.util.Mth.clamp(Double.isNaN(value) ? data.getDouble("base") : value,
                            data.getDouble("min"), data.getDouble("max"));
        }
    }
}
