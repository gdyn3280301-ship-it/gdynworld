package com.gaodynasty.gdynworld.internal.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.*;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.registries.*;
import java.util.concurrent.ConcurrentLinkedQueue;

@EventBusSubscriber(modid=GdynWorld.MOD_ID)
public final class SizeSync {
    private SizeSync() {}
    public record Size(float width,float height,float eye) {}
    public static final Size DEFAULT=new Size(0,0,0);
    static final DeferredRegister<AttachmentType<?>> REGISTRY=DeferredRegister.create(
            NeoForgeRegistries.Keys.ATTACHMENT_TYPES,GdynWorld.MOD_ID);
    private static final ConcurrentLinkedQueue<LivingEntity> pending=new ConcurrentLinkedQueue<>();
    private static final DeferredHolder<AttachmentType<?>,AttachmentType<Size>> TYPE=REGISTRY.register(
            "body_size",()->AttachmentType.builder(()->DEFAULT).sync(new AttachmentSyncHandler<Size>() {
                public void write(RegistryFriendlyByteBuf buf,Size s,boolean initial) {
                    buf.writeFloat(s.width).writeFloat(s.height).writeFloat(s.eye);
                }
                public Size read(IAttachmentHolder holder,RegistryFriendlyByteBuf buf,Size previous) {
                    Size size=new Size(buf.readFloat(),buf.readFloat(),buf.readFloat());
                    // The attachment is installed after read returns.
                    if(holder instanceof LivingEntity e) pending.add(e);
                    return size;
                }
            }).build());

    public static Size current(LivingEntity e) {
        return TYPE.isBound() && e.hasData(TYPE.get()) ? e.getData(TYPE.get()) : DEFAULT;
    }

    public static void apply(LivingEntity e,Size s) {
        if(e.level().isClientSide || !e.getServer().isSameThread())
            throw new IllegalStateException("Body size requires server thread");
        if(current(e)==s) return;
        e.setData(TYPE.get(),s);
        e.refreshDimensions();
    }

    @SubscribeEvent
    public static void size(EntityEvent.Size event) {
        if(event.getEntity() instanceof LivingEntity e) {
            Size s=current(e);
            if(s.width>0) event.setNewSize(EntityDimensions.scalable(s.width,s.height).withEyeHeight(s.eye));
        }
    }

    @EventBusSubscriber(modid=GdynWorld.MOD_ID,value=net.neoforged.api.distmarker.Dist.CLIENT)
    public static final class Client {
        @SubscribeEvent
        public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Pre event) {
            for(LivingEntity e;(e=pending.poll())!=null;) if(!e.isRemoved()) e.refreshDimensions();
        }
    }
}
