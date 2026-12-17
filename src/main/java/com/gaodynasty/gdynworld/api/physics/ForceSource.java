package com.gaodynasty.gdynworld.api.physics;

/**
 * 受力来源：每一步对每个受影响的物体问一次。只读 {@link Body}、往 {@link Forces} 里加，不要在这里改实体速度、
 * 发包或扫世界（引擎会把所有来源的结果合成一次写回）。具体的风、阻力、浮力、弹簧、目标速度控制器都写在脚本里。
 */
@FunctionalInterface
public interface ForceSource {
    void apply(Body body, Forces out);
}
