package com.gaodynasty.gdynworld.internal.registry;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.projectile.ScriptProjectile;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class GdynEntities {
    public static final DeferredRegister<EntityType<?>> REGISTER = DeferredRegister.create(Registries.ENTITY_TYPE, GdynWorld.MOD_ID);

    public static final DeferredHolder<EntityType<?>, EntityType<GdynNpc>> NPC = REGISTER.register("npc",
            () -> EntityType.Builder.<GdynNpc>of(GdynNpc::new, MobCategory.MISC)
                    .sized(0.6F, 1.8F)
                    .eyeHeight(1.62F)
                    .clientTrackingRange(10)
                    .build("npc"));

    public static final DeferredHolder<EntityType<?>, EntityType<ScriptProjectile>> SCRIPT_PROJECTILE = REGISTER.register("script_projectile",
            () -> EntityType.Builder.<ScriptProjectile>of(ScriptProjectile::new, MobCategory.MISC)
                    .sized(0.25F, 0.25F)
                    .clientTrackingRange(4)
                    .updateInterval(10)
                    .noSave()
                    .noSummon()
                    .build("script_projectile"));

    private GdynEntities() {}
}
