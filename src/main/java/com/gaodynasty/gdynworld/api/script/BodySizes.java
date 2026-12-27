package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.SizeSync;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.*;

/** Server thread only. Absolute box and eye coordinates in blocks, transient across saves. */
public final class BodySizes {
    private BodySizes() {}
    private static final ResourceLocation SCALE=ResourceLocation.fromNamespaceAndPath("gdynworld","script_scale");

    public static void set(LivingEntity entity,float width,float height,float eye) {
        SizeSync.Size next=dimensions(width,height,eye);
        if(!next.equals(SizeSync.current(entity))) SizeSync.apply(entity,next);
    }

    /** Last writer owns the override. Closing an older handle cannot clear a newer pose. */
    public static Subscription pose(ManagedScript owner,LivingEntity entity,float width,float height,float eye) {
        java.util.Objects.requireNonNull(owner);
        SizeSync.Size next=dimensions(width,height,eye);
        SizeSync.apply(entity,next);
        var ref=new java.lang.ref.WeakReference<>(entity);
        return owner.own((Subscription)()->{
            var target=ref.get();
            if(target!=null && !target.isRemoved() && SizeSync.current(target)==next) reset(target);
        });
    }

    private static SizeSync.Size dimensions(float width,float height,float eye) {
        if(!(width>0 && width<=64 && height>0 && height<=64 && eye>=0 && eye<=height))
            throw new IllegalArgumentException("Invalid body dimensions");
        return new SizeSync.Size(width,height,eye);
    }

    public static void reset(LivingEntity entity) { SizeSync.apply(entity,SizeSync.DEFAULT); }

    /** Vanilla visual and physical scale multiplier. Use 1 to release our modifier. */
    public static void scale(LivingEntity entity,double factor) {
        if(entity.level().isClientSide || !entity.getServer().isSameThread())
            throw new IllegalStateException("Scale requires server thread");
        if(!(factor>0 && Double.isFinite(factor))) throw new IllegalArgumentException("Invalid scale");
        var attr=entity.getAttribute(Attributes.SCALE);
        if(attr==null) throw new IllegalArgumentException("Missing scale attribute");
        var old=attr.getModifier(SCALE);
        if(old!=null && old.amount()==factor-1) return;
        attr.removeModifier(SCALE);
        if(factor!=1) attr.addTransientModifier(new AttributeModifier(SCALE,factor-1,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        entity.refreshDimensions();
    }
}
