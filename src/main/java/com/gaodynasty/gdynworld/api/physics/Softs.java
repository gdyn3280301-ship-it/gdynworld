package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import com.gaodynasty.gdynworld.internal.physics.soft.Lattice;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;

import java.util.List;

/**
 * 造软的东西。
 * <pre>
 * SoftBody flag = Softs.cloth(this, level, 3, 2).at(pos).look(Blocks.RED_WOOL.defaultBlockState()).spawn();
 * flag.pin(flag.edge(Direction.WEST), null);
 * flag.wind(new Vec3(8, 0, 0));
 * </pre>
 */
public final class Softs {
    private Softs() {}

    /** 一张躺平的布，{@code width} 沿 x，{@code length} 沿 z。要竖着就 {@link Builder#rotation}。 */
    public static Builder cloth(ScriptBase owner, ServerLevel level, double width, double length) {
        return new Builder(owner, level, new Vec3(width, 0, length));
    }

    /** 一块实心的果冻。 */
    public static Builder jelly(ScriptBase owner, ServerLevel level, Vec3 size) {
        if (size.y <= 0) throw new IllegalArgumentException("A jelly needs a height");
        return new Builder(owner, level, size);
    }

    public static List<SoftBody> near(ServerLevel level, Vec3 center, double radius) {
        return all(level).stream().filter(s -> s.center().closerThan(center, radius)).toList();
    }

    /** 归世界的、这个标签的。 */
    public static List<SoftBody> kept(ServerLevel level, String tag) {
        return all(level).stream().filter(s -> s.tag().equals(tag)).toList();
    }

    private static List<SoftBody> all(ServerLevel level) {
        return List.copyOf(Backends.of(level).softs(level));
    }

    public static final class Builder {
        public final ScriptBase owner;
        public final ServerLevel level;
        public final Vec3 size;
        public Vec3 position = Vec3.ZERO;
        public final Quaterniond orientation = new Quaterniond();
        public double gap, mass, softness, tear, friction = 0.6, damping = 0.4, gravityScale = 1;
        public BlockState block = Blocks.WHITE_WOOL.defaultBlockState();
        public String texture = "", tag = "";

        private Builder(ScriptBase owner, ServerLevel level, Vec3 size) {
            this.owner = owner;
            this.level = level;
            this.size = size;
            boolean cloth = size.y == 0;
            gap = cloth ? 0.25 : Math.max(0.25, Math.min(size.x, Math.min(size.y, size.z)) / 4);
            mass = cloth ? 0.15 * size.x * size.z : size.x * size.y * size.z;
            softness = cloth ? 1e-4 : 2e-3;
        }

        /** 中心放在哪。 */
        public Builder at(Vec3 position) {
            this.position = position;
            return this;
        }

        public Builder rotation(Quaterniondc q) {
            orientation.set(q).normalize();
            return this;
        }

        /** 点和点隔多远，越小越细也越费。最多 1024 个点。 */
        public Builder gap(double gap) {
            this.gap = gap;
            return this;
        }

        /** 整个多重。 */
        public Builder mass(double mass) {
            this.mass = mass;
            return this;
        }

        /** 每条连线受一单位力拉长多少格。布默认 0.0001，蹦床用 0.01 左右，果冻默认 0.002。 */
        public Builder softness(double softness) {
            this.softness = softness;
            return this;
        }

        /** 一条连线上的拉力超过这么多就断。默认扯不破。 */
        public Builder tear(double force) {
            tear = force;
            return this;
        }

        public Builder friction(double friction) {
            this.friction = friction;
            return this;
        }

        /** 每秒自己慢掉多少，空气阻力。默认 0.4。 */
        public Builder damping(double damping) {
            this.damping = damping;
            return this;
        }

        public Builder gravityScale(double scale) {
            gravityScale = scale;
            return this;
        }

        /** 用这个方块的贴图，一格一张。黏液块、玻璃这些透明的也行。 */
        public Builder look(BlockState block) {
            this.block = block;
            return this;
        }

        /** 用一张图铺满一面，内置外置贴图都行，写法同特效的贴图。 */
        public Builder look(String texture) {
            this.texture = texture;
            return this;
        }

        /** 归世界：跟着存档，脚本重载也留着。用 {@link Softs#kept} 找回来。 */
        public Builder keep(String tag) {
            if (tag.isBlank()) throw new IllegalArgumentException("Empty tag");
            this.tag = tag;
            return this;
        }

        public Lattice lattice() {
            return new Lattice(count(size.x), size.y == 0 ? 1 : count(size.y), count(size.z), (float) size.x, (float) size.y, (float) size.z);
        }

        private int count(double length) {
            return Math.max(2, (int) Math.round(length / gap) + 1);
        }

        public SoftBody spawn() {
            if (!(gap > 0.01) || !(mass > 0) || !(softness >= 0) || !(size.x > 0) || !(size.z > 0)) throw new IllegalArgumentException("Bad soft body: gap " + gap + ", mass " + mass + ", softness " + softness + ", size " + size);
            return Backends.of(level).soft(this);
        }
    }
}
