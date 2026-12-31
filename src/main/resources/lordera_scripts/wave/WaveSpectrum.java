package core.wave;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * 电磁波与光学基础频段定义（纯 Java、零 MC 服务端依赖）。
 * <p>
 * 出于性能与物理特征差异，波谱按传播模型拆分为两套快路径，不强行合并成重型网格：
 * <ul>
 *   <li>{@link Band#RADIO}：无线电波（全向/调谐选频，按 LC 谐振频率耦合，受距离平方反比与金属法拉第笼屏蔽）；</li>
 *   <li>{@link Band#MICROWAVE} / {@link Band#OPTICAL}：微波雷达与可见光/激光（直线射线追踪，支持镜面反射、透镜聚焦、金属回波与热吸收）。</li>
 * </ul>
 */
public final class WaveSpectrum {
    private WaveSpectrum() {}

    /** 电磁波频段分类。 */
    public enum Band {
        /** 无线电：穿墙绕射，被金属法拉第笼屏蔽，支持 LC 谐振选频。 */
        RADIO,
        /** 微波 / 雷达：直线束，遇金属强反射（RCS），遇水/生物吸收产热。 */
        MICROWAVE,
        /** 可见光 / 激光：直线束，遇镜面全反射、遇透镜聚焦、触发光敏元件。 */
        OPTICAL
    }

    /** 光学/微波/无线电器件角色。 */
    public enum Role {
        /** 全向无线电发射天线（频率由连接 LC 或档位决定）。 */
        ANTENNA_TX,
        /** 无线电接收天线（与发射同频谐振感应电动势）。 */
        ANTENNA_RX,
        /** 宽频无线电干扰机。 */
        JAMMER,
        /** 定向激光 / 微波发射器。 */
        BEAM_EMITTER,
        /** 光学/微波反射镜。 */
        MIRROR,
        /** 聚焦透镜 / 分光棱镜。 */
        LENS,
        /** 雷达旋转天线（探测金属刚体/结构回波）。 */
        RADAR,
        /** 光学/微波接收靶（太阳能聚光靶、光控接收器等）。 */
        RECEIVER
    }

    /** 一条传播中的电磁波束段（供客户端渲染激光/光束与服务端热/光耦合）。 */
    public record BeamSegment(Vec3 start, Vec3 end, Band band, double power, int colorRgb) {}

    /** 雷达回波采样点。 */
    public record RadarEcho(Vec3 worldPos, double rcs, double distance, double strength) {}

    /** 单点无线电接收场强读数。 */
    public static final class RadioReading {
        public double frequencyHz;
        public double signalStrength;
        public double inducedVolts;
        public boolean jammed;
    }

    /** 理想 LC 回路谐振频率 f = 1 / (2π√(LC))（Hz）。 */
    public static double lcFrequency(double inductanceH, double capacitanceF) {
        double lc = Math.max(1e-9, inductanceH * capacitanceF);
        return 1.0 / (2.0 * Math.PI * Math.sqrt(lc));
    }

    /** 发射频率与接收调谐频率的洛伦兹谐振耦合增益（0..1，Q 越高选频越尖锐）。 */
    public static double resonanceGain(double fTx, double fRx, double qFactor) {
        if (fTx <= 0 || fRx <= 0) return 0.0;
        double q = Math.max(0.5, qFactor);
        double detune = q * (fTx / fRx - fRx / fTx);
        return 1.0 / (1.0 + detune * detune);
    }

    /** 自由空间平方反比衰减（带 1m 软化防止零距奇异）。 */
    public static double inverseSquare(double power, double distance) {
        return power / (1.0 + distance * distance * 0.04);
    }
}
