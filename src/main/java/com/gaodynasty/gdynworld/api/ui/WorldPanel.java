package com.gaodynasty.gdynworld.api.ui;

import org.joml.Quaternionf;

/** 挂在世界里的一块界面，用 {@link Ui#world} 或 {@link Ui#onBody} 开。脚本重载、离开世界时自动关。 */
public interface WorldPanel {
    /** 面板中心在哪、朝哪，正面是 +Z。 */
    record Pose(double x, double y, double z, Quaternionf rotation) {}

    /** 多近能点（默认 12 格），多近看得见（默认 32 格）。 */
    WorldPanel setRanges(double interactBlocks, double renderBlocks);

    boolean isClosed();

    void close();
}
