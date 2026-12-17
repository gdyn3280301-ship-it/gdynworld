package com.gaodynasty.gdynworld.internal.client.fx;

/** 区块编译时的顶点缓冲（原版 BufferBuilder 由 mixin 实现）：设当前方块的材质编号，-1 = 不写。 */
public interface MaterialSink {
    void gdynworld$material(int id);

    int gdynworld$material();
}
