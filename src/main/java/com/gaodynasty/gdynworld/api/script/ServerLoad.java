package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.concurrent.LoadMeter;

/**
 * 服务器现在有多忙。可做可不做的事（装饰、远处的模拟、大范围搜索）先问一句再决定做多少，别自己量耗时。两端都能读，
 * 客户端的由服务端同步过来（约一秒一次）。
 * <pre>{@code
 * if (ServerLoad.atLeast(ServerLoad.Level.OVERLOADED)) return;   // 超载了，这批碎片就不生成了
 * int most = ServerLoad.share(150);                              // 空闲、正常 150，越忙越少
 * await(sleep(ServerLoad.stretch(20)));                          // 越忙隔得越久
 * ServerLoad.CHANGED.on(c -> ...);                               // 换档的时候告诉我（服务端）
 * }</pre>
 * 按最近一秒的平均一刻耗时分档。升档要连着半秒都忙，一次卡顿不算；降档要连着两秒低过门槛的 85%，每次降一档，所以不会来回跳。
 */
public final class ServerLoad {
    public enum Level {
        /** 空闲，不到 10 毫秒。 */
        IDLE(0),
        /** 正常，不到 30 毫秒。 */
        NORMAL(10),
        /** 吃紧，不到 45 毫秒：还是满 20 刻，但快没余量了。 */
        BUSY(30),
        /** 超载，不到 80 毫秒：已经或者马上掉刻。 */
        OVERLOADED(45),
        /** 严重超载，80 毫秒以上：一秒不到 13 刻。 */
        CRITICAL(80);

        /** 从多少毫秒开始算这一档。 */
        public final double from;

        Level(double from) {
            this.from = from;
        }

        /** 显示名的语言键。 */
        public String key() {
            return "load.gdynworld." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public record Change(Level from, Level to) {}

    /** 换档了，在服务端主线程上发。 */
    public static final Signal<Change> CHANGED = new Signal<>("lordera:server_load");

    private ServerLoad() {}

    public static Level level() {
        return LoadMeter.level();
    }

    public static boolean atLeast(Level level) {
        return level().compareTo(level) >= 0;
    }

    /** 最近一秒平均一刻多少毫秒。 */
    public static double ms() {
        return LoadMeter.average();
    }

    /** 最近一秒最慢的一刻多少毫秒。 */
    public static double worst() {
        return LoadMeter.worst();
    }

    /** 一刻 50 毫秒里还剩多少，超了是 0。 */
    public static double spare() {
        return Math.max(0, 50 - ms());
    }

    /** 数量上限按压力打折：空闲、正常全额，吃紧四分之三，超载一半，严重超载四分之一。至少 1。 */
    public static int share(int most) {
        return Math.min(most, Math.max(1, (int) (most * switch (level()) {
            case IDLE, NORMAL -> 1.0;
            case BUSY -> 0.75;
            case OVERLOADED -> 0.5;
            case CRITICAL -> 0.25;
        })));
    }

    /** 间隔按压力拉长：吃紧以前不变，超载两倍，严重超载四倍。总是原来的整数倍。 */
    public static int stretch(int ticks) {
        return ticks * (atLeast(Level.CRITICAL) ? 4 : atLeast(Level.OVERLOADED) ? 2 : 1);
    }
}
