package com.gaodynasty.gdynworld.api.script;

/**
 * 住户在建筑里待的一个位置（玩家走近时，在这里画出住户）。坐标是蓝图里的相对坐标（方块中心），建筑转了方向会自动跟着转；
 * {@code yaw} 是朝向（度，0 = 朝南，90 = 朝西，和原版一样）。
 */
public record Spot(double x, double y, double z, float yaw, Pose pose) {
    public enum Pose { STAND, SIT, SLEEP }

    public static Spot stand(double x, double y, double z, float yaw) {
        return new Spot(x, y, z, yaw, Pose.STAND);
    }

    public static Spot sit(double x, double y, double z, float yaw) {
        return new Spot(x, y, z, yaw, Pose.SIT);
    }

    public static Spot sleep(double x, double y, double z, float yaw) {
        return new Spot(x, y, z, yaw, Pose.SLEEP);
    }
}
