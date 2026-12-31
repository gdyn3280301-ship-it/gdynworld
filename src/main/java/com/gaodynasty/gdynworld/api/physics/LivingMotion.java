package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.physics.RulesPayload;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;

/**
 * Server-wide, multiplicative travel modifiers. Register/change on the server
 * thread. A value of 1 preserves the actual vanilla/modded input. The owner
 * releases its contribution on detach. Effective values are synced to players.
 */
public final class LivingMotion implements Handle {
    /** Relative dry grip, sensitivity to rain and steady walking speed. */
    public record Surface(float grip, float rain, float speed) {
        public Surface {
            if (!(grip >= 0 && grip <= 2 && rain >= 0 && rain <= 1 && speed >= 0 && speed <= 2))
                throw new IllegalArgumentException("Invalid walking surface");
        }
    }

    public record Factors(double gravity, double grip, double airControl, double wetGrip,
                          double inertia, double airTurn, boolean materials) {
        public Factors(double gravity, double grip, double airControl, double wetGrip) {
            this(gravity, grip, airControl, wetGrip, 0, 1, false);
        }
        public static final Factors DEFAULT = new Factors(1, 1, 1, 1);
        public Factors {
            if (!(gravity >= 0 && gravity <= 4 && grip >= 0 && grip <= 2
                    && airControl >= 0 && airControl <= 2 && wetGrip >= 0 && wetGrip <= 2
                    && inertia >= 0 && inertia <= 0.75 && airTurn >= 0 && airTurn <= 1))
                throw new IllegalArgumentException("Invalid travel multipliers");
        }
    }

    private static final ArrayList<LivingMotion> rules = new ArrayList<>();
    private static volatile Factors combined = Factors.DEFAULT;
    private static volatile Map<Block, Surface> surfaces = Map.of();
    private Map<Block, Surface> entries = Map.of();
    private final ScriptBase owner;
    private Factors values = Factors.DEFAULT;
    private boolean active = true;

    private LivingMotion(ScriptBase owner) { this.owner = owner; }

    public static LivingMotion register(ScriptBase owner) {
        var rule = owner.own(new LivingMotion(owner));
        rules.add(rule);
        return rule;
    }

    public void set(double gravity, double grip, double airControl, double wetGrip) {
        set(gravity, grip, airControl, wetGrip, 0, 1, false);
    }

    /** Inertia removes a fraction of grip. Air turn is the retained reverse input at speed. */
    public void set(double gravity, double grip, double airControl, double wetGrip,
                    double inertia, double airTurn, boolean materials) {
        if (!active) throw new IllegalStateException("Detached motion rule");
        if (values.gravity == gravity && values.grip == grip && values.airControl == airControl
                && values.wetGrip == wetGrip && values.inertia == inertia && values.airTurn == airTurn
                && values.materials == materials) return;
        values = new Factors(gravity, grip, airControl, wetGrip, inertia, airTurn, materials);
        refresh();
    }

    /** Replace this script's table in one operation. Last registered rule wins per block. */
    public void surfaces(Map<Block, Surface> table) {
        if (!active) throw new IllegalStateException("Detached motion rule");
        entries = Map.copyOf(table);
        refreshSurfaces();
    }

    private static void refreshSurfaces() {
        var all = new IdentityHashMap<Block, Surface>();
        for (var rule : rules) all.putAll(rule.entries);
        surfaces = java.util.Collections.unmodifiableMap(all);
    }

    public static Map<Block, Surface> serverSurfaces() {
        return server().materials ? surfaces : java.util.Collections.emptyMap();
    }

    public static Surface surface(LivingEntity e, Block block) {
        return (e.level().isClientSide ? com.gaodynasty.gdynworld.internal.physics.backend.WalkPayload.travel : surfaces).get(block);
    }

    private static void refresh() {
        double response = 1, turn = 1;
        boolean materials = false;
        double gravity = 1, grip = 1, air = 1, wet = 1;
        for (var rule : rules) {
            gravity *= rule.values.gravity;
            grip *= rule.values.grip;
            air *= rule.values.airControl;
            wet *= rule.values.wetGrip;
            response *= 1 - rule.values.inertia;
            turn *= rule.values.airTurn;
            materials |= rule.values.materials;
        }
        combined = new Factors(Math.min(4, gravity), Math.min(2, grip), Math.min(2, air), Math.min(2, wet),
                Math.min(0.75, 1 - response), turn, materials);
    }

    public static Factors server() {
        return GdynServerConfig.entityPhysics() ? combined : Factors.DEFAULT;
    }

    public static Factors of(LivingEntity entity) {
        return entity.level().isClientSide ? RulesPayload.travel : server();
    }

    /** Apply grip to the loss of speed, not the retained speed. Also used by moving decks. */
    public static float friction(LivingEntity entity, float original) {
        Factors f = of(entity);
        Surface surface = f.materials ? surface(entity, entity.level().getBlockState(entity.getOnPos()).getBlock()) : null;
        return friction(entity, original, f, surface);
    }

    public static float friction(LivingEntity entity, float original, Factors f, Surface surface) {
        if (!(original > 0 && original < 1)) return original;
        // Very slick modded surfaces already coast. Fade out extra inertia on ice.
        double grip = f.grip * (1 - f.inertia * Math.min(1, (1 - original) * 2.5));
        if (surface != null) grip *= surface.grip;
        double rain = f.materials ? (surface == null ? 0 : surface.rain) : 1;
        if (rain > 0 && f.wetGrip != 1 && entity.level().isRaining() && entity.level().isRainingAt(entity.blockPosition()))
            grip *= 1 + rain * (f.wetGrip - 1);
        if (grip == 1) return original;
        // Vanilla divides acceleration by slickness cubed. Avoid near-zero denominators.
        return (float) Math.clamp(1 - (1 - original) * grip, Math.min(original, 0.5), 0.999);
    }

    /** Only attenuate steering away from the existing horizontal trajectory. */
    public static float steering(LivingEntity e, Vec3 input, float acceleration, Factors f) {
        double scale = f.airControl;
        Vec3 v = e.getDeltaMovement();
        double vv = v.horizontalDistanceSqr(), ii = input.horizontalDistanceSqr();
        if (f.airTurn < 1 && vv > 0.0025 && ii > 1e-7) {
            float yaw = e.getYRot() * ((float) Math.PI / 180);
            float sin = Mth.sin(yaw), cos = Mth.cos(yaw);
            double dot = ((input.x * cos - input.z * sin) * v.x + (input.z * cos + input.x * sin) * v.z)
                    / Math.sqrt(vv * ii);
            double weight = Math.clamp((vv - 0.0025) / 0.0375, 0, 1);
            scale *= 1 - (1 - f.airTurn) * weight * Math.clamp((1 - dot) * 0.5, 0, 1);
        }
        return (float) (acceleration * scale);
    }

    @Override public boolean active() { return active; }
    @Override public void close() {
        if (!active) return;
        active = false;
        rules.remove(this);
        if (!entries.isEmpty()) refreshSurfaces();
        refresh();
        owner.disown(this);
    }
}
