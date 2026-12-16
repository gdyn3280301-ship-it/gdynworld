package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 手持物品的动作：写在物品脚本（{@link ItemScript}）或它的组件里，方法收 {@code (ServerPlayer 玩家, ItemStack 手里的物品)}。
 * 客户端脚本把一个键绑到动作名（{@code ClientKeys.define("mypack:reload", 键).heldItemAction("reload")}），
 * 玩家按键时手里的物品有这个动作才发给服务端，服务端交给这个方法。同一个键对不同物品做不同的事。
 * <pre>{@code
 * @Action("reload")
 * public void reload(ServerPlayer player, ItemStack gun) { ... }
 * }</pre>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Action {
    /** 动作名（不带命名空间也行，按物品分开找）。 */
    String value();
}
