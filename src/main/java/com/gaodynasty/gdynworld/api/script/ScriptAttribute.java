package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.attribute.AttributeSlots;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import org.jetbrains.annotations.Nullable;

/** A script-defined vanilla attribute. Declare a static field in the script. */
public final class ScriptAttribute implements AdditionalSlots.Definition {
    private final String id;
    private final double initial;
    private double min = -AttributeSlots.LIMIT;
    private double max = AttributeSlots.LIMIT;

    private ScriptAttribute(String id, double initial) {
        this.id = AdditionalSlots.requireId(id);
        if (!Double.isFinite(initial)) {
            throw new IllegalArgumentException("Attribute default must be finite");
        }
        this.initial = initial;
    }

    public static ScriptAttribute define(String id, double initial) {
        return new ScriptAttribute(id, initial);
    }

    public ScriptAttribute range(double min, double max) {
        if (!Double.isFinite(min) || !Double.isFinite(max) || min > max
                || min < -AttributeSlots.LIMIT || max > AttributeSlots.LIMIT) {
            throw new IllegalArgumentException("Invalid attribute range");
        }
        this.min = min;
        this.max = max;
        return this;
    }

    /** Becomes available after the script loader has assigned the slot. */
    @Nullable
    public Holder<Attribute> holder() {
        int slot = AdditionalSlots.index(kind(), id);
        return slot < 0 ? null : AttributeSlots.POOL.holder(slot);
    }

    public double value(LivingEntity entity) {
        var h = holder();
        return h != null && entity.getAttributes().hasAttribute(h) ? entity.getAttributeValue(h) : defaultValue();
    }

    public boolean base(LivingEntity entity, double value) {
        var h = holder();
        var instance = h == null ? null : entity.getAttribute(h);
        if (instance == null) {
            return false;
        }
        instance.setBaseValue(h.value().sanitizeValue(value));
        return true;
    }

    private double defaultValue() {
        return net.minecraft.util.Mth.clamp(initial, min, max);
    }

    @Override public String id() { return id; }
    @Override public AdditionalSlots.Kind kind() { return AdditionalSlots.Kind.ATTRIBUTE; }

    @Override
    public CompoundTag encode(MinecraftServer server) {
        var tag = new CompoundTag();
        tag.putDouble("min", min);
        tag.putDouble("max", max);
        tag.putDouble("base", defaultValue());
        return tag;
    }
}
