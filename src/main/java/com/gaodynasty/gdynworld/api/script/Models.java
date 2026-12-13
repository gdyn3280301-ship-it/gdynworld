package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.script.ModelSync;
import net.minecraft.world.entity.LivingEntity;

/** 服务端临时模型，同一实体同 ID 替换。常驻外观用 LivingScript.models() 跟随挂载。 */
public final class Models {
    private Models() {}

    public static void attach(LivingEntity entity, ScriptModel model) {
        ModelSync.change(entity, model.id(), model);
    }

    public static void remove(LivingEntity entity, ScriptModel model) { remove(entity, model.id()); }

    public static void remove(LivingEntity entity, String id) {
        ModelSync.change(entity, id, null);
    }
}
