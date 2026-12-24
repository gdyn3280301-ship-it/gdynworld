package com.gaodynasty.gdynworld.api.physics;

/**
 * 装在气室里的气体。
 *
 * @param id   名字，存档用
 * @param lift 一格能提起多重，1 是一格石头。越高的地方空气越稀，提得越少
 * @param leak 每秒自己少掉几成：热气会凉，氦气不会
 */
public record Gas(String id, double lift, double leak) {
    public static final Gas HOT_AIR = new Gas("lordera:hot_air", 0.4, 0.03), HELIUM = new Gas("lordera:helium", 0.5, 0);

    public Gas {
        if (id == null || id.isEmpty() || !(lift >= -100 && lift <= 100) || !(leak >= 0 && leak <= 20)) throw new IllegalArgumentException("Invalid gas");
    }
}
