package com.gaodynasty.gdynworld.internal.entity;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * 走路时会被哪些实体挡住。绝大多数生物永远不挡人，只有船、潜影贝这些重写过 {@code canBeCollidedWith} 的类会；
 * 原版每走一步还是把附近每个实体都问一遍。这里每个 16 格的段记着里面有几个「可能挡人」的，一个都没有就整段跳过，
 * 有的照原版逐个问，结果不变。
 */
public final class Hard {
    /** 有脚本让 NPC 变成刚性的以后一直是 true，那时候 NPC 也要逐个问。 */
    private static volatile boolean npcs;

    private static final ClassValue<Boolean> CAN_BLOCK = overrides("canBeCollidedWith");
    private static final ClassValue<Boolean> OWN_RULE = overrides("canCollideWith", Entity.class);

    private Hard() {}

    private static ClassValue<Boolean> overrides(String method, Class<?>... args) {
        return new ClassValue<>() {
            @Override
            protected Boolean computeValue(Class<?> type) {
                try {
                    return type.getMethod(method, args).getDeclaringClass() != Entity.class;
                } catch (ReflectiveOperationException | LinkageError e) {
                    return true;   // 问不出来就当会挡，照原版来
                }
            }
        };
    }

    public static boolean counts(Object entity) {
        return !(entity instanceof GdynNpc) && CAN_BLOCK.get(entity.getClass());
    }

    public static void rigidNpcs() {
        npcs = true;
    }

    /** 这个实体走路时能不能用段上的计数。船、矿车会被任何推得动的挡住，照原版。 */
    public static boolean quick(@Nullable Entity mover) {
        return !npcs && (mover == null || mover instanceof GdynNpc || !OWN_RULE.get(mover.getClass()));
    }
}
