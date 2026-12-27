package com.gaodynasty.gdynworld.internal.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots.Kind;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.EnumMap;
import java.util.function.Consumer;

public final class EntitySlots {
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,GdynWorld.MOD_ID);
    private static final EnumMap<Kind,SlotPool<EntityType<?>>> pools=new EnumMap<>(Kind.class);
    private EntitySlots() {}

    static void register(IEventBus bus) {
        create(Kind.CREATURE,MobCategory.CREATURE);
        create(Kind.MONSTER,MobCategory.MONSTER);
        create(Kind.MISC,MobCategory.MISC);
        TYPES.register(bus);
        bus.addListener(EntitySlots::attributes);
    }

    private static void create(Kind kind,MobCategory category) {
        String key="mob_"+category.getName();
        pools.put(kind,SlotPool.create(TYPES,key,key+"_",8,i->EntityType.Builder.<SlotMob>of(
                (type,level)->new SlotMob(type,level,kind,i),category)
                .sized(.6f,1.8f).clientTrackingRange(10).build(GdynWorld.MOD_ID+":"+key+"_"+i)));
    }

    static SlotPool<EntityType<?>> pool(Kind kind) { return pools.get(kind); }

    @SuppressWarnings("unchecked")
    public static EntityType<SlotMob> type(Kind kind,int slot) {
        return (EntityType<SlotMob>)pool(kind).get(slot);
    }

    public static void each(Consumer<EntityType<SlotMob>> visitor) {
        pools.forEach((kind,pool)->{
            for(int i=0;i<pool.size();i++) visitor.accept(type(kind,i));
        });
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        var attributes=Mob.createMobAttributes().build();
        each(type->event.put(type,attributes));
    }
}
