package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import com.gaodynasty.gdynworld.internal.physics.backend.PressureWave;
import com.gaodynasty.gdynworld.internal.physics.backend.WaveGpu;
import com.gaodynasty.gdynworld.api.physics.BlastMaterial;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * 自定义爆炸构建器：支持球/椭球/锥形/空心环、大半径按圈分帧破坏、真实抛飞碎石、
 * 坑面方块转化、{@link Sides} 友伤控制、解耦伤害与击退（含负击退黑洞内爆）、
 * 命中回调与 TNT 连锁引爆，并触发原版 {@link ExplosionEvent.Detonate}。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Explosions {
    public enum Shape { SPHERE, ELLIPSOID, CONE, RING }

    /** 炸了，原版和别的模组的也算。只会在服务端线程发。 */
    public record Blast(ServerLevel level, Vec3 center, float radius, @Nullable Entity source, boolean breaksBlocks) {}

    public static final Signal<Blast> BLAST = new Signal<>("lordera:blast");

    @SubscribeEvent
    static void onDetonate(ExplosionEvent.Detonate event) {
        var e = event.getExplosion();
        if (BLAST.listened() && event.getLevel() instanceof ServerLevel s) BLAST.emit(new Blast(s, e.center(), e.radius(), e.getDirectSourceEntity(), e.interactsWithBlocks()));
    }

    private static final List<PendingJob> JOBS = new ArrayList<>();

    private Explosions() {}

    public static Builder at(ServerLevel level, Vec3 center) {
        return new Builder(level, center);
    }

    public static Builder at(ServerLevel level, double x, double y, double z) {
        return new Builder(level, new Vec3(x, y, z));
    }

    public static final class Builder {
        private final ServerLevel level;
        private final Vec3 center;
        private Shape shape = Shape.SPHERE;
        private float rx = 4.0F, ry = 4.0F, rz = 4.0F;
        private float innerRadius = 0.0F;
        private Vec3 coneDir = new Vec3(0, 0, 1);
        private float coneCos = 0.7F;

        @Nullable private Entity source;
        private boolean friendlyFire = false;
        private float damage = 14.0F;
        private float knockback = 1.4F;
        @Nullable private BiConsumer<LivingEntity, Float> onHit;

        private boolean breaksBlocks = true;
        private float maxResistance = 12.0F;
        private float dropChance = 0.3F;
        private int flyingDebris = 0;
        private boolean fire = false;
        private boolean chainTnt = true;
        private int blocksPerTick = 256;
        private float power = 0;
        private double waveImpulse = -1;
        private boolean cracksOnly;
        private boolean asyncGpu;
        private boolean traverse = true;

        /** Opt in to deferred server delivery for eligible waves. Never waits on the render thread. */
        public Builder waveGpu() { asyncGpu=true; return this; }

        /** Carry a pressure pulse through loaded, linked portals, at most one hop. */
        public Builder wavePortals(boolean enabled) { traverse=enabled; return this; }

        private Builder snapshot(ServerLevel target, Vec3 point) {
            Builder b=new Builder(target,point);
            b.shape=shape; b.rx=rx; b.ry=ry; b.rz=rz; b.innerRadius=innerRadius;
            b.coneDir=coneDir; b.coneCos=coneCos;
            b.source=source; b.friendlyFire=friendlyFire; b.damage=damage;
            b.knockback=knockback; b.onHit=onHit; b.breaksBlocks=breaksBlocks;
            b.maxResistance=maxResistance; b.dropChance=dropChance; b.flyingDebris=flyingDebris;
            b.fire=fire; b.chainTnt=chainTnt; b.blocksPerTick=blocksPerTick;
            b.power=power; b.waveImpulse=waveImpulse; b.cracksOnly=cracksOnly; b.material=material;
            b.transformSurface=transformSurface; b.onBlockBroken=onBlockBroken;
            b.silent=silent; b.sound=sound; b.soundVolume=soundVolume; b.soundPitch=soundPitch;
            b.asyncGpu=asyncGpu; b.traverse=traverse;
            return b;
        }

        /** Pressure-wave terrain and hull wear only. Requires DAMAGE and breaksBlocks(true).
         * No holes, block drops or block-fire callbacks. Entity and rigid-body impulses are independent. */
        public Builder waveCracksOnly() {
            cracksOnly = true;
            return this;
        }
        @Nullable private Function<BlockState,BlastMaterial> material;

        /** Optional per-blast overrides. Pure server-thread lookup, once per distinct state.
         * Return null to use the built-in response. Only used with pressureWave. */
        public Builder waveMaterial(Function<BlockState,BlastMaterial> rule) {
            material = rule;
            return this;
        }

        /** 可选局部压力波。最大半径 15 格，冲量单位为质量单位·格/秒。0 仍计算遮挡，但不推动刚体。 */
        public Builder pressureWave(double impulse) {
            if (!Double.isFinite(impulse) || impulse < 0) throw new IllegalArgumentException("Invalid wave impulse");
            waveImpulse = impulse;
            return this;
        }
        @Nullable private Function<BlockState, @Nullable BlockState> transformSurface;
        @Nullable private BiConsumer<BlockPos, BlockState> onBlockBroken;

        private boolean silent = false;
        private SoundEvent sound = SoundEvents.GENERIC_EXPLODE.value();
        private float soundVolume = 3.0F;
        private float soundPitch = 0.9F;

        private Builder(ServerLevel level, Vec3 center) {
            this.level = level;
            this.center = center;
        }

        public Builder sphere(float radius) {
            this.shape = Shape.SPHERE;
            this.rx = this.ry = this.rz = Math.max(0.5F, radius);
            return this;
        }

        public Builder ellipsoid(float rx, float ry, float rz) {
            this.shape = Shape.ELLIPSOID;
            this.rx = Math.max(0.5F, rx);
            this.ry = Math.max(0.5F, ry);
            this.rz = Math.max(0.5F, rz);
            return this;
        }

        public Builder cone(Vec3 dir, float length, float halfAngleDeg) {
            this.shape = Shape.CONE;
            this.coneDir = dir.lengthSqr() > 1e-6 ? dir.normalize() : new Vec3(0, 0, 1);
            this.rx = this.ry = this.rz = Math.max(1.0F, length);
            this.coneCos = (float) Math.cos(Math.toRadians(Mth.clamp(halfAngleDeg, 5.0F, 89.0F)));
            return this;
        }

        public Builder ring(float innerRadius, float outerRadius, float halfHeight) {
            this.shape = Shape.RING;
            this.innerRadius = Math.max(0.0F, innerRadius);
            this.rx = this.rz = Math.max(this.innerRadius + 0.5F, outerRadius);
            this.ry = Math.max(0.5F, halfHeight);
            return this;
        }

        public Builder source(@Nullable Entity source) { this.source = source; return this; }
        public Builder friendlyFire(boolean allow) { this.friendlyFire = allow; return this; }
        public Builder damage(float maxDamage) { this.damage = Math.max(0.0F, maxDamage); return this; }
        /** 击退强度；传负数可做成黑洞内爆拉扯效果。 */
        public Builder knockback(float strength) { this.knockback = strength; return this; }
        public Builder onHit(BiConsumer<LivingEntity, Float> cb) { this.onHit = cb; return this; }

        public Builder breaksBlocks(boolean breaks) { this.breaksBlocks = breaks; return this; }
        public Builder maxResistance(float maxRes) { this.maxResistance = maxRes; return this; }
        /**
         * 炸力从中心往外冲，碰到墙就被吃掉：躲在墙后伤得轻，硬墙后面的方块炸不到，走廊里冲得远。不写就是整个范围一起没。
         *
         * @param power 和原版一个意思，TNT 是 4。冲不出 {@code sphere} 这些画的范围
         */
        public Builder power(float power) { this.power = Math.clamp(power, 0, 64); return this; }
        public Builder dropChance(float chance) { this.dropChance = Mth.clamp(chance, 0.0F, 1.0F); return this; }
        public Builder flyingDebris(int maxCount) { this.flyingDebris = Math.max(0, maxCount); return this; }
        public Builder fire(boolean ignite) { this.fire = ignite; return this; }
        public Builder chainTnt(boolean chain) { this.chainTnt = chain; return this; }
        public Builder blocksPerTick(int limit) { this.blocksPerTick = Math.max(16, limit); return this; }
        public Builder transformSurface(Function<BlockState, @Nullable BlockState> fn) { this.transformSurface = fn; return this; }
        public Builder onBlockBroken(BiConsumer<BlockPos, BlockState> cb) { this.onBlockBroken = cb; return this; }

        public Builder silent() { this.silent = true; return this; }
        public Builder sound(SoundEvent sound, float volume, float pitch) {
            this.sound = sound;
            this.soundVolume = volume;
            this.soundPitch = pitch;
            this.silent = false;
            return this;
        }

        public void detonate() {
            if (waveImpulse>=0) {
                if (!level.getServer().isSameThread()) throw new IllegalStateException("Wave requires the server thread");
                snapshot(level,center).start(traverse ? new PressureWave.Scope() : null,null);
            } else start(null,null);
        }

        private void start(PressureWave.Scope scope, PressureWave.Outlet outlet) {
            float maxR = Math.max(rx, Math.max(ry, rz));
            if (waveImpulse < 0 && (cracksOnly || asyncGpu || material != null))
                throw new IllegalStateException("Wave options require pressureWave()");
            if (waveImpulse >= 0 && !(maxR <= 15)) throw new IllegalArgumentException("Wave radius exceeds 15");
            PressureWave wave = waveImpulse < 0 ? null : new PressureWave(level,source,center,maxR,fire,breaksBlocks);
            if (wave!=null && scope!=null) wave.route(scope,outlet, p -> inside(p.x-center.x,p.y-center.y,p.z-center.z));
            if (!silent) {
                level.playSound(null, center.x, center.y, center.z, sound, SoundSource.BLOCKS, soundVolume, soundPitch);
            }
            level.sendParticles(maxR >= 3.0F ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION,
                    center.x, center.y, center.z, Math.max(1, (int) (maxR * 0.6F)),
                    rx * 0.25, ry * 0.25, rz * 0.25, 0.05);

            // 1. 收集受影响方块与实体
            if (wave != null) wave.prepare(p -> inside(p.getX()+.5-center.x, p.getY()+.5-center.y,
                    p.getZ()+.5-center.z), maxResistance, material);
            List<Entity> affected = collectEntities();

            // 2. 触发 NeoForge ExplosionEvent.Detonate 兼容领地/他模组过滤
            Explosion dummy = wave != null ? wave : new Explosion(level, source, center.x, center.y, center.z, maxR, fire,
                    breaksBlocks ? Explosion.BlockInteraction.DESTROY : Explosion.BlockInteraction.KEEP);
            if (wave == null && breaksBlocks) dummy.getToBlow().addAll(power > 0 ? burst() : collectBlocks());
            NeoForge.EVENT_BUS.post(new ExplosionEvent.Detonate(level, dummy, affected));
            if (wave==null) finish(dummy,null,null,affected,maxR,null);
            else wave.resolve(power > 0 ? power : maxR, dropChance, cracksOnly, asyncGpu,
                    expected -> finish(dummy,wave,scope,affected,maxR,expected));
        }

        private void finish(Explosion dummy, PressureWave wave, PressureWave.Scope scope, List<Entity> affected,
                            float maxR, java.util.Map<BlockPos,BlockState> expected) {
            if (wave != null && waveImpulse > 0) wave.push(waveImpulse);
            List<BlockPos> finalBlocks = new ArrayList<>(dummy.getToBlow());

            // 3. 结算实体伤害、击退与命中回调
            DamageSource ds = level.damageSources().explosion(dummy);
            for (Entity e : affected) {
                if (!(e instanceof LivingEntity living) || !living.isAlive() || living.level()!=level) continue;
                if (!friendlyFire && source != null) {
                    Relation rel = Sides.relation(source, living);
                    if (rel == Relation.SELF || rel == Relation.ALLY) continue;
                }
                double dist = living.position().add(0, living.getBbHeight() * 0.5, 0).distanceTo(center);
                float falloff = Mth.clamp(1.0F - (float) (dist / Math.max(0.5, maxR + 0.5)), 0.15F, 1.0F);
                BlockPos sample = BlockPos.containing(living.getBoundingBox().getCenter());
                if (wave != null) {
                    falloff = wave.pressure(sample);
                    if (falloff <= .001F || scope!=null && !scope.first(living)) continue;
                } else if (power > 0) falloff *= Math.max(0.05F, Explosion.getSeenPercent(center, living));
                float dmg = damage * falloff;
                if (dmg > 0.0F) {
                    living.hurt(ds, dmg);
                }
                if (Math.abs(knockback) > 1e-4F) {
                    Vec3 dir = living.position().add(0, living.getBbHeight() * 0.4, 0).subtract(center);
                    Vec3 norm = dir.lengthSqr() > 1e-5 ? dir.normalize() : new Vec3(0, 1, 0);
                    if (wave != null) norm = wave.flow(sample,norm);
                    double kb = knockback * falloff;
                    living.push(norm.x * kb, Math.max(kb > 0 ? 0.25 : -0.1, norm.y * kb), norm.z * kb);
                    living.hurtMarked = true;
                }
                if (onHit != null) {
                    onHit.accept(living, dmg);
                }
            }

            // 4. 方块破坏：按距中心由近到远排序；超过单刻预算则自动按圈分帧
            if (!finalBlocks.isEmpty()) {
                finalBlocks.sort(Comparator.comparingDouble(p -> p.distToCenterSqr(center.x, center.y, center.z)));
                PendingJob job = new PendingJob(level, center, source, finalBlocks, dropChance, flyingDebris,
                        fire, chainTnt, blocksPerTick, transformSurface, onBlockBroken);
                job.expected = expected;
                if (!job.step()) {
                    JOBS.add(job);
                }
            }
            if (wave!=null) for (var exit:wave.outlets()) {
                Builder child=snapshot(exit.level(),exit.center()).sphere(exit.radius());
                child.power=power>0 ? power : maxR;
                child.asyncGpu=false;
                child.silent=true;
                child.start(scope,exit);
            }
        }

        private boolean inside(double dx, double dy, double dz) {
            return switch (shape) {
                case SPHERE -> (dx * dx + dy * dy + dz * dz) <= rx * rx;
                case ELLIPSOID -> (dx * dx) / (rx * rx) + (dy * dy) / (ry * ry) + (dz * dz) / (rz * rz) <= 1.0;
                case CONE -> {
                    double d2 = dx * dx + dy * dy + dz * dz;
                    if (d2 > rx * rx) yield false;
                    if (d2 < 1e-4) yield true;
                    double dot = (dx * coneDir.x + dy * coneDir.y + dz * coneDir.z) / Math.sqrt(d2);
                    yield dot >= coneCos;
                }
                case RING -> {
                    if (Math.abs(dy) > ry) yield false;
                    double h2 = dx * dx + dz * dz;
                    yield h2 >= innerRadius * innerRadius && h2 <= rx * rx;
                }
            };
        }

        /** 原版那一套射线，方向多少按范围大小定。 */
        private List<BlockPos> burst() {
            var out = new java.util.LinkedHashSet<BlockPos>();
            float reach = Math.max(rx, Math.max(ry, rz));
            int n = Mth.clamp((int) (reach * 4), 16, 64);
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) for (int k = 0; k < n; k++) {
                if (i != 0 && j != 0 && k != 0 && i != n - 1 && j != n - 1 && k != n - 1) continue;
                Vec3 way = new Vec3(i * 2.0 / (n - 1) - 1, j * 2.0 / (n - 1) - 1, k * 2.0 / (n - 1) - 1).normalize().scale(0.3);
                float left = power * (0.7F + level.random.nextFloat() * 0.6F);
                double x = 0, y = 0, z = 0;
                for (; left > 0; left -= 0.225F, x += way.x, y += way.y, z += way.z) {
                    if (shape == Shape.RING ? Math.abs(y) > ry || x * x + z * z > rx * rx : !inside(x, y, z)) break;
                    p.set(Mth.floor(center.x + x), Mth.floor(center.y + y), Mth.floor(center.z + z));
                    if (level.isOutsideBuildHeight(p)) break;
                    BlockState s = level.getBlockState(p);
                    if (s.isAir()) continue;
                    float res = Math.max(s.getBlock().getExplosionResistance(), s.getFluidState().getExplosionResistance());
                    left -= (res + 0.3F) * 0.3F;
                    if (left > 0 && res <= maxResistance && s.getFluidState().isEmpty() && inside(x, y, z)) out.add(p.immutable());
                }
            }
            return new ArrayList<>(out);
        }

        private List<BlockPos> collectBlocks() {
            List<BlockPos> list = new ArrayList<>();
            int minX = Mth.floor(center.x - rx), maxX = Mth.ceil(center.x + rx);
            int minY = Math.max(level.getMinBuildHeight(), Mth.floor(center.y - ry));
            int maxY = Math.min(level.getMaxBuildHeight() - 1, Mth.ceil(center.y + ry));
            int minZ = Mth.floor(center.z - rz), maxZ = Mth.ceil(center.z + rz);
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            for (int y = minY; y <= maxY; y++) {
                double dy = (y + 0.5) - center.y;
                for (int x = minX; x <= maxX; x++) {
                    double dx = (x + 0.5) - center.x;
                    for (int z = minZ; z <= maxZ; z++) {
                        double dz = (z + 0.5) - center.z;
                        if (!inside(dx, dy, dz)) continue;
                        mp.set(x, y, z);
                        BlockState st = level.getBlockState(mp);
                        if (st.isAir() || st.getFluidState().isSource()) continue;
                        float res = st.getBlock().getExplosionResistance();
                        if (res < 0 || res > maxResistance) continue;
                        list.add(mp.immutable());
                    }
                }
            }
            return list;
        }

        private List<Entity> collectEntities() {
            AABB box = new AABB(center.x - rx - 1, center.y - ry - 1, center.z - rz - 1,
                    center.x + rx + 1, center.y + ry + 1, center.z + rz + 1);
            List<Entity> out = new ArrayList<>();
            for (Entity e : level.getEntities(null, box)) {
                Vec3 p = e.position().add(0, e.getBbHeight() * 0.5, 0);
                if (inside(p.x - center.x, p.y - center.y, p.z - center.z)) {
                    out.add(e);
                }
            }
            return out;
        }
    }

    private static final class PendingJob {
        final ServerLevel level;
        final Vec3 center;
        @Nullable final Entity source;
        final List<BlockPos> blocks;
        @Nullable java.util.Map<BlockPos,BlockState> expected;
        final float dropChance;
        int debrisLeft;
        final boolean fire;
        final boolean chainTnt;
        final int budget;
        @Nullable final Function<BlockState, @Nullable BlockState> transformSurface;
        @Nullable final BiConsumer<BlockPos, BlockState> onBlockBroken;
        int cursor = 0;

        PendingJob(ServerLevel level, Vec3 center, @Nullable Entity source, List<BlockPos> blocks,
                   float dropChance, int flyingDebris, boolean fire, boolean chainTnt, int budget,
                   @Nullable Function<BlockState, @Nullable BlockState> transformSurface,
                   @Nullable BiConsumer<BlockPos, BlockState> onBlockBroken) {
            this.level = level;
            this.center = center;
            this.source = source;
            this.blocks = blocks;
            this.dropChance = dropChance;
            this.debrisLeft = flyingDebris;
            this.fire = fire;
            this.chainTnt = chainTnt;
            this.budget = budget;
            this.transformSurface = transformSurface;
            this.onBlockBroken = onBlockBroken;
        }

        boolean step() {
            RandomSource rnd = level.random;
            int end = Math.min(blocks.size(), cursor + budget);
            for (; cursor < end; cursor++) {
                BlockPos pos = blocks.get(cursor);
                if (!level.isLoaded(pos)) continue;
                BlockState st = level.getBlockState(pos);
                if (st.isAir() || expected!=null && expected.get(pos)!=st) continue;

                if (chainTnt && st.is(Blocks.TNT)) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    PrimedTnt tnt = new PrimedTnt(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5,
                            source instanceof LivingEntity l ? l : null);
                    tnt.setFuse(10 + rnd.nextInt(15));
                    level.addFreshEntity(tnt);
                } else {
                    if (debrisLeft > 0 && st.isSolid() && rnd.nextFloat() < 0.12F) {
                        debrisLeft--;
                        FallingBlockEntity fbe = FallingBlockEntity.fall(level, pos, st);
                        Vec3 dir = Vec3.atCenterOf(pos).subtract(center).normalize();
                        fbe.setDeltaMovement(dir.x * (0.4 + rnd.nextDouble() * 0.5),
                                0.45 + rnd.nextDouble() * 0.45,
                                dir.z * (0.4 + rnd.nextDouble() * 0.5));
                    } else {
                        if (dropChance > 0 && rnd.nextFloat() < dropChance) {
                            Block.dropResources(st, level, pos, level.getBlockEntity(pos), source, net.minecraft.world.item.ItemStack.EMPTY);
                        }
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }

                if (onBlockBroken != null) {
                    onBlockBroken.accept(pos, st);
                }

                // 坑底表面处理（转换或点火）
                BlockPos below = pos.below();
                BlockState belowSt = level.getBlockState(below);
                if (!belowSt.isAir()) {
                    if (transformSurface != null) {
                        BlockState replaced = transformSurface.apply(belowSt);
                        if (replaced != null && replaced != belowSt) {
                            level.setBlock(below, replaced, Block.UPDATE_CLIENTS);
                        }
                    }
                    if (fire && rnd.nextInt(4) == 0 && level.getBlockState(pos).isAir() && belowSt.isSolidRender(level, below)) {
                        level.setBlock(pos, BaseFireBlock.getState(level, pos), Block.UPDATE_CLIENTS);
                    }
                }
            }
            return cursor >= blocks.size();
        }
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        // Deliver after existing jobs so a new GPU completion never consumes two budgets in one tick.
        if (!JOBS.isEmpty()) {
            int count=JOBS.size();
            try {
                for (int i=0; i<count; i++) {
                    PendingJob job=JOBS.get(i);
                    if (job.step()) JOBS.set(i,null);
                }
            } finally {
                JOBS.removeIf(java.util.Objects::isNull);
            }
        }
        WaveGpu.tick(event.getServer());
    }

    @SubscribeEvent
    static void onStop(ServerStoppingEvent event) {
        WaveGpu.stop();
        JOBS.clear();
    }
}
