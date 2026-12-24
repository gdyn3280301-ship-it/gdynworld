package com.gaodynasty.lordera.creation.blueprint;

import net.minecraft.network.chat.Component;

/** 蓝图里给人看的字。节点和引脚按 ID 找语言键，别的脚本登记的节点没写语言键时用它自己带的名字。 */
public final class BlueprintText {
    private static final String KEY = "gui.lordera_creation.blueprint.";

    private BlueprintText() {}

    public static Component of(String key, Object... args) { return Component.translatable(KEY + key, args); }

    public static String title(BlueprintNodes.Def def) {
        return Component.translatableWithFallback(KEY + "node." + def.type(), def.title()).getString();
    }

    public static String pin(BlueprintNodes.Def def, BlueprintNodes.Pin pin) {
        return Component.translatableWithFallback(KEY + "pin." + def.type() + "." + pin.id(), pin.label()).getString();
    }
}
