package com.gaodynasty.gdynworld.internal.state;

/**
 * 「这种方块烫不烫」记在方块状态上。原版寻路每看一格就要问周围 26 格，每次查五个标签和方块。
 * 答案只看状态和标签，标签重新绑定就全部作废（{@link #stale}）。
 */
public final class Burning {
    /** 状态上的一个数：代数 × 2 + 答案。0 是没算过。一个数一起写，寻路线程读到的不会是半新半旧。 */
    public interface Known {
        int gdynworld$burning();

        void gdynworld$setBurning(int known);
    }

    private static volatile int age = 1;

    private Burning() {}

    public static int age() {
        return age;
    }

    public static synchronized void stale() {
        age++;
    }
}
