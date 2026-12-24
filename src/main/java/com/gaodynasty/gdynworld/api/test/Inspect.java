package com.gaodynasty.gdynworld.api.test;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Consider;
import com.gaodynasty.gdynworld.api.script.Professions;
import com.gaodynasty.gdynworld.api.script.Targets;
import com.gaodynasty.gdynworld.api.script.TreeView;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.script.AttachmentList;
import com.gaodynasty.gdynworld.internal.script.ScriptCarrier;
import com.gaodynasty.gdynworld.internal.testing.Trace;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 把游戏里的一个东西写成给 AI 看的文字，或者逐刻记下来。只在服务端主线程调，只读。
 * 东西用准星指，或者写它的 UUID（刚体、实体都有）。
 */
public final class Inspect {
    private static final double REACH = 64;

    private Inspect() {}

    /** 准星指着的：刚体、实体、方块里最近的一个，都没有是 null。 */
    public static @Nullable Object aimed(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Vec3 from = player.getEyePosition(), to = from.add(player.getLookAngle().scale(REACH));
        BlockHitResult block = level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        Object best = null;
        double near = REACH;
        if (block.getType() != HitResult.Type.MISS) {
            best = block;
            near = block.getLocation().distanceTo(from);
        }
        var body = Bodies.available(level) ? Bodies.ray(level, from, to) : null;
        if (body != null && body.distance() < near) {
            best = body.body();
            near = body.distance();
        }
        Vec3 end = from.add(player.getLookAngle().scale(near));
        var hit = ProjectileUtil.getEntityHitResult(level, player, from, end, new AABB(from, end).inflate(1), e -> !e.isSpectator() && e.isPickable());
        return hit != null ? hit.getEntity() : best;
    }

    /** 按 UUID 找刚体或实体；空的就用准星。 */
    public static @Nullable Object find(ServerPlayer player, @Nullable String id) {
        if (id == null || id.isBlank()) return aimed(player);
        UUID uuid = UUID.fromString(id.strip());
        Entity e = player.serverLevel().getEntity(uuid);
        return e != null ? e : Bodies.find(player.serverLevel(), uuid);
    }

    /** 写成文字，每行一项。 */
    public static String describe(ServerPlayer player, @Nullable Object target) {
        var out = new StringBuilder();
        line(out, "looking from", player.level().dimension().location() + " " + v(player.getEyePosition()) + " towards " + v(player.getLookAngle()));
        switch (target) {
            case null -> line(out, "target", "nothing within " + (int) REACH + " blocks");
            case RigidBody b -> body(out, b);
            case Entity e -> entity(out, e);
            case BlockHitResult h -> {
                var state = player.level().getBlockState(h.getBlockPos());
                line(out, "target", "block " + state + " at " + h.getBlockPos().toShortString() + " face " + h.getDirection());
                var be = player.level().getBlockEntity(h.getBlockPos());
                if (be != null) line(out, "block entity", cut(be.saveWithoutMetadata(player.registryAccess()).toString()));
            }
            default -> line(out, "target", target.toString());
        }
        return out.toString();
    }

    private static void body(StringBuilder out, RigidBody b) {
        line(out, "target", "rigid body " + b.id() + (b.tag().isEmpty() ? "" : " tag " + b.tag()));
        line(out, "position", v(b.position()) + "  up " + v(b.pose().rotate(new Vec3(0, 1, 0))));
        line(out, "velocity", v(b.velocity()) + " blocks/s  spin " + v(b.spin()) + " rad/s");
        line(out, "mass", n(b.mass()) + (b.asleep() ? "  asleep" : "  awake") + (b.simulated() ? "" : "  not simulated"));
        line(out, "backend", Bodies.backend(b.level()));
        int i = 0;
        for (Joints.Joint j : Backends.of(b.level()).joints(b)) {
            RigidBody other = j.first() == b ? j.second() : j.first();
            line(out, "joint " + i++, j.getClass().getSimpleName() + " to " + (other == null ? "world" : other.id()) + "  force " + n(j.force()) + "  torque " + n(j.torque()));
        }
        if (!b.data().isEmpty()) line(out, "data", cut(b.data().toString()));
        if (b instanceof BodyBase base) scripts(out, base.scripts());
    }

    private static void entity(StringBuilder out, Entity e) {
        line(out, "target", BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()) + " \"" + e.getName().getString() + "\" " + e.getUUID());
        line(out, "position", v(e.position()) + "  velocity " + v(e.getDeltaMovement().scale(20)) + " blocks/s" + (e.onGround() ? "  on ground" : ""));
        if (e.getVehicle() != null) line(out, "riding", e.getVehicle().getUUID().toString());
        if (e instanceof LivingEntity l) {
            line(out, "health", n(l.getHealth()) + " / " + n(l.getMaxHealth()));
            if (!l.getActiveEffects().isEmpty()) line(out, "effects", l.getActiveEffects().toString());
        }
        if (e instanceof GdynNpc npc) {
            line(out, "profession", Professions.get(npc));
            Entity locked = Targets.lockedBy(npc);
            if (locked != null) line(out, "locked on", locked.getName().getString() + " " + locked.getUUID());
            for (TreeView.BranchInfo b : TreeView.of(npc)) {
                line(out, "task", "[" + b.zone() + "] " + b.key() + " \"" + b.label() + "\" priority " + b.priority() + " " + b.state() + "/" + b.phase()
                        + (b.suspended() ? " suspended" : "") + (b.held() == 0 ? "" : " holds body bits " + Long.toBinaryString(b.held())));
                node(out, b.root(), 1);
            }
            for (Consider c : Consider.recent(npc)) line(out, "decision", "tick " + c.time() + " " + c + (c.accepted() ? "" : " refused"));
            scripts(out, npc.attachments());
        } else if (e instanceof ScriptCarrier c) scripts(out, c.lordera$list());
    }

    private static void node(StringBuilder out, @Nullable TreeView.NodeInfo n, int depth) {
        if (n == null || out.length() > 24000) return;
        out.append("  ".repeat(depth)).append("- ").append(n.kind());
        if (n.id() != null) out.append(" #").append(n.id());
        if (!n.phase().isEmpty()) out.append(' ').append(n.phase());
        out.append(' ').append(n.status());
        if (!n.params().isEmpty()) out.append(' ').append(cut(n.params().toString()));
        out.append('\n');
        for (TreeView.NodeInfo c : n.children()) node(out, c, depth + 1);
    }

    private static void scripts(StringBuilder out, @Nullable AttachmentList list) {
        if (list == null) return;
        for (AttachmentList.Rec r : list.recs())
            line(out, "script", r.script + (r.on ? "" : " (off)") + (r.params.isEmpty() ? "" : " params " + cut(r.params.toString())) + (r.state.isEmpty() ? "" : " state " + cut(r.state.toString())));
    }

    // ---- 逐刻记 ----

    /** 一次记录：每刻调 {@link #tick}，够数了 {@link #csv} 拿结果。 */
    public static final class Recording {
        private final Trace trace = new Trace();
        private final int ticks;
        private int done;

        private Recording(int ticks) {
            this.ticks = ticks;
        }

        /** 返回 true = 记完了。 */
        public boolean tick() {
            if (done < ticks) trace.sample(done++);
            return done >= ticks;
        }

        public String csv() {
            return String.join("\n", trace.peakLines()) + "\n" + trace.csv();
        }
    }

    /** 从现在起记 {@code ticks} 刻：位置、速度，刚体还有转速和每个连接的受力。方块不能记，返回 null。 */
    public static @Nullable Recording record(@Nullable Object target, int ticks) {
        var r = new Recording(ticks);
        if (target instanceof RigidBody b) {
            r.trace.add("body", new String[]{"x", "y", "z", "vx", "vy", "vz", "wx", "wy", "wz", "up", "asleep"}, () -> {
                if (!b.active()) return null;
                Vec3 p = b.position(), v = b.velocity(), w = b.spin();
                return new double[]{p.x, p.y, p.z, v.x, v.y, v.z, w.x, w.y, w.z, b.pose().rotate(new Vec3(0, 1, 0)).y, b.asleep() ? 1 : 0};
            });
            int i = 0;
            for (Joints.Joint j : Backends.of(b.level()).joints(b)) {
                String name = "joint" + i++;
                j.force();
                r.trace.add(name, new String[]{"force", "torque"}, () -> j.active() ? new double[]{j.force(), j.torque()} : null);
                r.trace.peak(name + ".force");
                r.trace.peak(name + ".torque");
            }
            return r;
        }
        if (!(target instanceof Entity e)) return null;
        r.trace.add("entity", new String[]{"x", "y", "z", "vx", "vy", "vz", "yaw", "ground", "health"}, () -> {
            if (e.isRemoved()) return null;
            Vec3 p = e.position(), v = e.getDeltaMovement().scale(20);
            return new double[]{p.x, p.y, p.z, v.x, v.y, v.z, e.getYRot(), e.onGround() ? 1 : 0, e instanceof LivingEntity l ? l.getHealth() : Double.NaN};
        });
        return r;
    }

    /** 一直记着玩家身边最近一段时间的东西，出问题了倒回去看。 */
    public static final class Recent {
        private static final int KEEP = 200, MOST = 32;
        private static final double RADIUS = 16;

        private record Row(long tick, String name, Vec3 at, Vec3 velocity) {}

        private final ArrayDeque<List<Row>> frames = new ArrayDeque<>();

        /** 每刻一次。 */
        public void tick(ServerPlayer player) {
            ServerLevel level = player.serverLevel();
            long t = level.getGameTime();
            var rows = new ArrayList<Row>();
            rows.add(new Row(t, "player " + player.getUUID(), player.position(), player.getKnownMovement().scale(20)));
            if (Bodies.available(level)) for (RigidBody b : Bodies.near(level, player.position(), RADIUS)) {
                if (rows.size() >= MOST) break;
                rows.add(new Row(t, "body " + b.id(), b.position(), b.velocity()));
            }
            for (Entity e : level.getEntities(player, player.getBoundingBox().inflate(RADIUS))) {
                if (rows.size() >= MOST) break;
                rows.add(new Row(t, e.getType().toShortString() + " " + e.getUUID(), e.position(), e.getDeltaMovement().scale(20)));
            }
            if (frames.size() >= KEEP) frames.removeFirst();
            frames.add(rows);
        }

        public void clear() {
            frames.clear();
        }

        public String csv() {
            var out = new StringBuilder("tick,name,x,y,z,vx,vy,vz\n");
            for (List<Row> f : frames) for (Row r : f)
                out.append(String.format(Locale.ROOT, "%d,%s,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f\n", r.tick, r.name, r.at.x, r.at.y, r.at.z, r.velocity.x, r.velocity.y, r.velocity.z));
            return out.toString();
        }
    }

    private static void line(StringBuilder out, String name, String value) {
        out.append(name).append(": ").append(value).append('\n');
    }

    private static String cut(String s) {
        return s.length() <= 600 ? s : s.substring(0, 600) + "…";
    }

    private static String v(Vec3 p) {
        return String.format(Locale.ROOT, "(%.3f, %.3f, %.3f)", p.x, p.y, p.z);
    }

    private static String n(double d) {
        return String.format(Locale.ROOT, "%.4g", d);
    }
}
