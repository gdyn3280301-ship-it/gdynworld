package com.gaodynasty.gdynworld.internal.entity;

/**
 * 找实体时先说好只要哪一类，整段都没有这一类的就跳过，不逐个问。段里各有几个由
 * {@code EntitySectionMixin} 数着。结果和逐个问一样，因为问的人自己还会再筛一遍。
 */
public final class Sift {
    /** 挡路的，见 {@link Hard}。 */
    public static final int BLOCKING = 1;
    /** 漏斗能拿东西的，见 {@link Stores}。 */
    public static final int STORING = 2;

    private static final ThreadLocal<int[]> ONLY = ThreadLocal.withInitial(() -> new int[1]);

    private Sift() {}

    /** 接下来在这个线程上只找这一类。返回原来的，用完传回 {@link #end}。 */
    public static int begin(int kind) {
        int[] a = ONLY.get();
        int was = a[0];
        a[0] = kind;
        return was;
    }

    public static void end(int was) { ONLY.get()[0] = was; }

    public static int only() { return ONLY.get()[0]; }
}
