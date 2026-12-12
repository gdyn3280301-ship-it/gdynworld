package com.gaodynasty.gdynworld.api.script;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * 一种「资源」：需求 / 供给 / 库存都用它说「是什么东西」。分几类，结算方式不同：
 * <ul>
 *   <li>{@link Kind#ITEM} 物品、{@link Kind#FLUID} 液体（毫桶）、{@link Kind#ENERGY} 电（FE）、{@link Kind#CUSTOM} 自定义库存：
 *       <b>守恒</b>，可以从一个库存转到另一个（搬运或者远程）；</li>
 *   <li>{@link Kind#STAT} 状态值（饱食度、士气……）：只能由「服务」补上，不能搬；</li>
 *   <li>{@link Kind#SERVICE} 服务（治疗、住宿……）：有容量，上门享受。</li>
 * </ul>
 * 写法：{@code Res.item(Items.STONE)}、{@code Res.fluid(Fluids.WATER)}、{@code Res.ENERGY}、{@code Res.stat("hunger")}、
 * {@code Res.custom("Mine:mana")}；文字形式 {@code "item:minecraft:stone"}，用 {@link #parse} 读。
 */
public record Res(Kind kind, String id) {
    public enum Kind { ITEM, FLUID, ENERGY, STAT, SERVICE, CUSTOM }

    /** 电（FE），只有一种。 */
    public static final Res ENERGY = new Res(Kind.ENERGY, "fe");
    /** 状态值：生命。 */
    public static final Res HEALTH = new Res(Kind.STAT, "health");
    /** 服务：施工（建筑坏了需要它；建筑工提供它，渠道是上工）。 */
    public static final Res CONSTRUCTION = new Res(Kind.SERVICE, "gdynworld:construction");

    public static Res item(Item item) {
        return new Res(Kind.ITEM, BuiltInRegistries.ITEM.getKey(item).toString());
    }

    public static Res fluid(Fluid fluid) {
        return new Res(Kind.FLUID, BuiltInRegistries.FLUID.getKey(fluid).toString());
    }

    public static Res stat(String name) {
        return new Res(Kind.STAT, name);
    }

    public static Res service(String name) {
        return new Res(Kind.SERVICE, name);
    }

    /** 脚本自己的库存资源（比如「研究点」「魔力」），存在建筑身上。id 建议「脚本名:名字」。 */
    public static Res custom(String id) {
        return new Res(Kind.CUSTOM, id);
    }

    private static final String STAFF = "lordera:staff/";

    /** 服务：这个职位缺人（生产建筑写了 {@code role} 的转换没人在岗时，核心按空位发这个需求，调度派闲着的人去入职）。 */
    public static Res staff(String role) {
        return new Res(Kind.SERVICE, STAFF + role);
    }

    public boolean isStaff() {
        return kind == Kind.SERVICE && id.startsWith(STAFF);
    }

    /** 缺人需求的职位 ID（不是缺人需求返回 null）。 */
    @Nullable
    public String staffRole() {
        return isStaff() ? id.substring(STAFF.length()) : null;
    }

    /** 能不能在库存之间转移（物品、液体、电、自定义）。 */
    public boolean isStock() {
        return kind == Kind.ITEM || kind == Kind.FLUID || kind == Kind.ENERGY || kind == Kind.CUSTOM;
    }

    @Nullable
    public Item asItem() {
        return kind == Kind.ITEM ? BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)) : null;
    }

    @Nullable
    public Fluid asFluid() {
        return kind == Kind.FLUID ? BuiltInRegistries.FLUID.get(ResourceLocation.parse(id)) : null;
    }

    @Override
    public String toString() {
        return kind.name().toLowerCase(java.util.Locale.ROOT) + ":" + id;
    }

    /** 读文字形式（{@code "item:minecraft:stone"}、{@code "energy:fe"}…）。读不了返回 null。 */
    @Nullable
    public static Res parse(String text) {
        int i = text.indexOf(':');
        if (i <= 0) {
            return null;
        }
        try {
            return new Res(Kind.valueOf(text.substring(0, i).toUpperCase(java.util.Locale.ROOT)), text.substring(i + 1));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
