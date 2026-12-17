package com.gaodynasty.gdynworld.internal.client.script;

/** 脚本列表的分组：内置是模组 ID；外置是「包 ID/文件夹」，界面先按包、再按文件夹分两级。 */
final class ScriptGroups {
    private ScriptGroups() {}

    static String top(String group) {
        int i = group.indexOf('/');
        return i < 0 ? group : group.substring(0, i);
    }

    static String sub(String group) {
        int i = group.indexOf('/');
        return i < 0 ? "" : group.substring(i + 1);
    }
}
