package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.attribute.AttributeSlots;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import org.jetbrains.annotations.Nullable;

public abstract class AttributeScript extends ScriptBase {
    public abstract String id();
    public double defaultValue() { return 0; }
    public void configure(ScriptAttribute def) {}

    public static @Nullable Holder<Attribute> holderOf(String id) {
        return ContentLookup.holder(id, AdditionalSlots.Kind.ATTRIBUTE, AttributeSlots.POOL, BuiltInRegistries.ATTRIBUTE);
    }

    public static @Nullable Attribute attributeOf(String id) {
        var holder = holderOf(id);
        return holder == null ? null : holder.value();
    }

    public final double value(LivingEntity entity) {
        var holder = holderOf(id());
        return holder != null && entity.getAttributes().hasAttribute(holder)
                ? entity.getAttributeValue(holder) : defaultValue();
    }

    public final boolean base(LivingEntity entity, double value) {
        if (!Double.isFinite(value)) return false;
        var holder = holderOf(id());
        var instance = holder == null ? null : entity.getAttribute(holder);
        if (instance == null) return false;
        instance.setBaseValue(holder.value().sanitizeValue(value));
        return true;
    }
}
