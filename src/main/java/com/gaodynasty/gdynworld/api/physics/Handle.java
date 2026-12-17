package com.gaodynasty.gdynworld.api.physics;

/** 一次登记。{@link #close} 可以重复调；脚本重载时被换掉的脚本登记的会自动撤掉，物体离开世界时它身上的也撤掉。 */
public interface Handle extends AutoCloseable {
    @Override
    void close();

    boolean active();
}
