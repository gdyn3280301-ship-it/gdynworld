package com.gaodynasty.gdynworld.api.script;

/**
 * 建筑的一个职位（岗位）：稳定 ID、容量、显示名（语言键）、组、颜色。建筑脚本在 {@link BuildingScript#roles} 里返回，
 * 几个脚本声明的职位取并集（同一个 ID 取最大容量）。住户按 NPC UUID 和职位 ID 存档；容量缩小时已有的住户不动，只限制新的入住。
 * <pre>{@code
 * public List<Role> roles(BuildingInstance b) {
 *     return List.of(Role.of("smith", 2).name("role.Forge.smith").color(0xFFE0A060));
 * }
 * }</pre>
 */
public record Role(String id, int capacity, String name, String group, int color) {
    /** 内置的默认职位：住户。 */
    public static final String RESIDENT = "lordera:resident";

    public static Role of(String id, int capacity) {
        return new Role(id, Math.max(0, capacity), "role." + id.replace(':', '.'), "", 0);
    }

    public Role name(String langKey) {
        return new Role(id, capacity, langKey, group, color);
    }

    public Role group(String g) {
        return new Role(id, capacity, name, g, color);
    }

    public Role color(int argb) {
        return new Role(id, capacity, name, group, argb);
    }

    public Role capacity(int n) {
        return new Role(id, Math.max(0, n), name, group, color);
    }
}
