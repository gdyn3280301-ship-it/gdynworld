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
                    .clientTrackingRange(10)
                    .updateInterval(2)   // 脚本运动（追踪、环绕）客户端算不出来：勤同步
                    .noSave()
                    .noSummon()
                    .build("script_projectile"));

    public static final DeferredHolder<EntityType<?>, EntityType<com.gaodynasty.gdynworld.internal.projectile.ScriptArrow>> SCRIPT_ARROW = REGISTER.register("script_arrow",
            () -> EntityType.Builder.<com.gaodynasty.gdynworld.internal.projectile.ScriptArrow>of(com.gaodynasty.gdynworld.internal.projectile.ScriptArrow::new, MobCategory.MISC)
                    .sized(0.5F, 0.5F)
                    .eyeHeight(0.13F)
                    .clientTrackingRange(10)
                    .updateInterval(2)
                    .noSave()
                    .noSummon()
                    .build("script_arrow"));

    /**
     * 原版自然刷怪用的占位：包里 {@code "mode": "vanilla"} 的刷怪规则把它登记进原版刷怪表，原版算好位置、光照和名额后，
     * 在初始化这一步被取消，换成按模板生成的 NPC。它自己从不进世界（{@link com.gaodynasty.gdynworld.internal.world.NaturalSpawns}）。
     */
    public static final DeferredHolder<EntityType<?>, EntityType<com.gaodynasty.gdynworld.internal.world.SpawnMarker>> SPAWN_MARKER = REGISTER.register("natural_npc",
            () -> EntityType.Builder.<com.gaodynasty.gdynworld.internal.world.SpawnMarker>of(com.gaodynasty.gdynworld.internal.world.SpawnMarker::new, MobCategory.MONSTER)
                    .sized(0.6F, 1.8F)
                    .noSave()
                    .noSummon()
                    .build("natural_npc"));

    /** 坐在刚体上用的，看不见（{@link com.gaodynasty.gdynworld.api.physics.Seats}）。 */
    public static final DeferredHolder<EntityType<?>, EntityType<com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity>> SEAT = REGISTER.register("seat",
            () -> EntityType.Builder.<com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity>of(com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity::new, MobCategory.MISC)
                    .sized(0.01F, 0.01F)
                    .clientTrackingRange(10)
                    .updateInterval(20)   // 客户端按刚体自己算
                    .noSave()
                    .noSummon()
                    .build("seat"));

    private GdynEntities() {}
}
