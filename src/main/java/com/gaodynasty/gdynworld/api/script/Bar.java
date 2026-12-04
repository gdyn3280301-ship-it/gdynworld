package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.economy.Stock;

/**
 * 建筑的一条条子：<b>只是一个视图</b>，显示什么由脚本算（库存里还有多少绿宝石、能量还剩多少……），本身不存任何数据，
 * 也不存在一个叫「绿宝石」的属性。单位面板、建筑窗口里显示。
 * <ul>
 *   <li>{@code label} 是语言键，{@code progress} 是 0～1，{@code text} 是右边的文字（空字符串不显示）；</li>
 *   <li>{@code color} 和 {@code color2}：两种颜色，条子从左到右在两种颜色之间渐变；{@code color2} 是 0 就是单色。</li>
 * </ul>
 */
public record Bar(String label, float progress, int color, int color2, String text) {
    public static final int DEFAULT_COLOR = 0xFF3F7BD9;

    /** 一条蓝色的条，不带文字。 */
    public static Bar of(String label, float progress) {
        return new Bar(label, progress, DEFAULT_COLOR, 0, "");
    }

    public static Bar of(String label, float progress, int color) {
        return new Bar(label, progress, color, 0, "");
    }

    /** 按数值：进度 = value / max，右边显示「value/max」。 */
    public static Bar of(String label, float value, float max, int color) {
        return new Bar(label, max > 0 ? value / max : 0, color, 0, Math.round(value) + "/" + Math.round(max));
    }

    /** 渐变色的条：从 {@code from} 渐变到 {@code to}（左到右）。 */
    public static Bar gradient(String label, float progress, int from, int to) {
        return new Bar(label, progress, from, to, "");
    }

    /** 渐变色、按数值。 */
    public static Bar gradient(String label, float value, float max, int from, int to) {
        return new Bar(label, max > 0 ? value / max : 0, from, to, Math.round(value) + "/" + Math.round(max));
    }

    /**
     * 库存视图：这座建筑的库存里有多少这种资源（物品、液体、电、自定义），满格是 {@code max}。
     * 例如 {@code Bar.stock(b, "bar.Bank.emerald", Res.item(Items.EMERALD), 640, 0xFF2ECC71, 0xFF0B6E3A)}。
     */
    public static Bar stock(BuildingInstance building, String label, Res res, long max, int from, int to) {
        long have = building.level() != null ? Stock.amount(building.level(), building, res) : 0;
        return new Bar(label, max > 0 ? Math.min(1, have / (float) max) : 0, from, to, have + "/" + max);
    }

    /** 换文字（比如「37 个」「1.2k FE」）。 */
    public Bar withText(String t) {
        return new Bar(label, progress, color, color2, t);
    }
}
