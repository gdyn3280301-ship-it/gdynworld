package creation.physics;

import com.gaodynasty.gdynworld.api.physics.RigidBody;

import java.util.List;

/** 物体上能调的数：推进器、气球、陀螺仪各自的，和谁都有的。推力、升力记在 {@link RigidBody#data()} 里。 */
public final class Props {
    private static final Links.Prop
            POWER = new Links.Prop("power", 120, 1.25, true, 0, 1e6, 5),
            LIFT = new Links.Prop("lift", 45, 1.25, true, 0, 1e5, 5),
            HOLD = new Links.Prop("hold", 400, 1.25, true, 0, 1e6, 5),
            LEVEL = new Links.Prop("level", 1, 0.25, false, 0, 4, 0),
            DRAG = new Links.Prop("drag", 1, 0.25, false, 0, 10, 0),
            ZONE = new Links.Prop("zone", 0, 1, false, 0, 3, 0),
            ZONE_SPEED = new Links.Prop("zone_speed", -1, 0.5, false, 0, 60, 0),
            ZONE_POWER = new Links.Prop("zone_power", -1, 1.25, true, 0, 1e6, 20),
            TOUGH = new Links.Prop("tough", 1, 1.25, true, 0, 1000, 0.1);

    private Props() {}

    public static boolean is(RigidBody b, Class<?> script) {
        return b.tag().equals(KitItem.NS + "physics/" + script.getSimpleName());
    }

    public static List<Links.Prop> of(RigidBody b) {
        if (is(b, TrackAnchor.class)) return List.of(ZONE, ZONE_SPEED, ZONE_POWER);
        if (is(b, Gyro.class)) return List.of(HOLD, LEVEL, DRAG);
        return is(b, Thruster.class) ? List.of(POWER, DRAG) : is(b, Balloon.class) ? List.of(LIFT, DRAG) : List.of(DRAG, TOUGH);
    }

    public static double get(RigidBody b, String key) {
        if (key.equals("zone_speed")) return zoneSpeed(b);
        if (key.equals("zone_power")) return zonePower(b);
        for (Links.Prop p : List.of(POWER, LIFT, ZONE, HOLD, LEVEL)) if (p.key().equals(key)) return Links.get(b.data(), p);
        return key.equals("drag") ? b.drag() : b.strength();
    }

    /** 这段轨道的速度，没调过的按种类给：链条慢慢拉，刹车刹到慢速，弹射一下子推快。 */
    public static double zoneSpeed(RigidBody b) {
        return b.data().contains("zone_speed") ? b.data().getDouble("zone_speed") : new double[]{0, 4, 4, 25}[(int) get(b, "zone")];
    }

    public static double zonePower(RigidBody b) {
        return b.data().contains("zone_power") ? b.data().getDouble("zone_power") : new double[]{0, 600, 400, 300}[(int) get(b, "zone")];
    }

    public static void set(RigidBody b, String key, double v) {
        switch (key) {
            case "drag" -> b.drag(v);
            case "tough" -> b.strength(v);
            default -> b.data().putDouble(key, v);
        }
        b.push(new net.minecraft.world.phys.Vec3(0, 1e-3, 0));   // 睡着的叫醒
    }
}
