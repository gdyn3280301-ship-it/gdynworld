package core;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Damages;
import com.gaodynasty.gdynworld.api.physics.Decor;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Sounds;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 核心内置规则脚本 core:BasicImpacts：物理物体（船、车、场景物品）撞到东西的声音和碎屑，撞到人掉血、撞飞；
 * 快压断时最吃紧的地方开裂、掉渣、嘎吱响，断的时候沿着断面喷碎屑和灰。
 * 用的都是公开接口 {@link Bodies#IMPACT} 和 {@link Bodies#BLOW}，关掉这个脚本就只剩物理。
 * 某一种物体要特别的声音，在它自己的脚本里用 {@code body.onHit}。
 */
@Script(defaultOn = true)
public class BasicImpacts extends RuleScript {
    static final Param.Dbl VOLUME = Param.decimal("volume", 1).range(0, 2).step(0.1);
    static final Param.Dbl DAMAGE = Param.decimal("damage", 1).range(0, 5).step(0.1);
    static final Param.Dbl SAFE = Param.decimal("safe", 5).range(0, 40).step(0.5);
    static final Param.Dbl KNOCKBACK = Param.decimal("knockback", 1).range(0, 3).step(0.1);

    static final Param.Dbl DENTS = Param.decimal("dents", 1).range(0, 3).step(0.25);
    static final Param.Dbl CRACKS = Param.decimal("cracks", 1).range(0, 3).step(0.25);
    /** 用掉几成强度开始有动静。 */
    private static final double WARN = 0.65;

    /** 一个物体几刻里只响一次，滚下坡不会响成一片。 */
    private final Map<RigidBody, Integer> rang = new WeakHashMap<>();

    @Override
    public void onAttach(MinecraftServer server) {
        own(Bodies.IMPACT.on(this::bang));
        own(Bodies.IMPACT.on(this::dent));
        own(Bodies.BLOW.on(this::blow));
        own(Bodies.RUB.on(this::rub));
        own(Bodies.SPLIT.on(this::split));
        own(Damages.WORN.on(this::shatter));
    }

    private int shattered, shatterTick;

    /** 方块被打碎：溅出几块碎片。一刻里碎很多就少溅点。 */
    private void shatter(Damages.Worn w) {
        if (w.after() < 1 || CRACKS.get(this) <= 0) return;
        int now = w.level().getServer().getTickCount();
        if (now != shatterTick) shattered = 0;
        shatterTick = now;
        Vec3 at = BlockPiece.real(w.level(), w.pos());
        if (at == null || ++shattered > 24) return;
        ServerLevel real = (ServerLevel) BlockPiece.realLevel(w.level());
        for (int i = 0; i < (shattered < 8 ? 3 : 1); i++) chunk(real, w.state(), at.add(real.random.nextDouble() - 0.5, real.random.nextDouble() - 0.5, real.random.nextDouble() - 0.5), Vec3.ZERO);
    }

    /** 上次被撞飞是哪一刻。 */
    private final Map<LivingEntity, Integer> flung = new WeakHashMap<>();

    private void bang(RigidBody.Hit h) {
        RigidBody b = h.body();
        ServerLevel level = b.level();
        int now = level.getServer().getTickCount();
        if (VOLUME.get(this) <= 0 || now - rang.getOrDefault(b, -100) < 5) return;
        rang.put(b, now);
        // 两个物体相撞两边都会来，对面那一份不再响
        if (h.other() != null) rang.put(h.other(), now);
        double speed = h.impulse() / b.mass();
        BlockState own = made(b, h.point().add(h.normal().scale(0.2)));
        BlockState hit = h.other() != null ? made(h.other(), h.point().subtract(h.normal().scale(0.2))) : level.getBlockState(BlockPos.containing(h.point().subtract(h.normal().scale(0.2))));
        Vec3 p = h.point();
        if (h.other() == null && hit.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
            level.sendParticles(ParticleTypes.SPLASH, p.x,p.y,p.z, (int)Math.min(128, 8+speed*5), .8,.25,.8,.35);
            level.playSound(null,p.x,p.y,p.z,net.minecraft.sounds.SoundEvents.GENERIC_SPLASH,
                    net.minecraft.sounds.SoundSource.BLOCKS,(float)Math.min(4,VOLUME.get(this)*speed*.2),.75F);
            return;
        }
        var a = own.getSoundType();
        Sounds.emit(level, p, "gdynworld:impact/" + family(own)).param("speed", speed).param("mass", b.mass()).volume(VOLUME.get(this));
        if (speed > 6 && (a == SoundType.METAL || hit.getSoundType() == SoundType.METAL)) com.gaodynasty.gdynworld.api.script.Vfx.play("gdynworld:sparks", com.gaodynasty.gdynworld.api.script.Vfx.args(level).at(p));
        if (hit.isAir()) return;
        if (!family(hit).equals(family(own))) Sounds.emit(level, p, "gdynworld:impact/" + family(hit)).param("speed", speed).param("mass", b.mass()).volume(VOLUME.get(this) * 0.7);
        if (speed > 3) level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, hit), p.x, p.y, p.z, (int) Math.min(40, speed * 3), 0.3, 0.1, 0.3, 0.05);
    }

    /** 这种方块响起来算哪一类，声音事件按类分：{@code gdynworld:impact/metal}、{@code scrape/wood}……换资源包就能换声音。 */
    static String family(BlockState s) {
        var t = s.getSoundType();
        if (t == SoundType.METAL || t == SoundType.ANVIL || t == SoundType.CHAIN || t == SoundType.LANTERN || t == SoundType.NETHERITE_BLOCK || t == SoundType.COPPER || t == SoundType.COPPER_BULB || t == SoundType.COPPER_GRATE) return "metal";
        if (t == SoundType.GLASS || t == SoundType.AMETHYST || t == SoundType.AMETHYST_CLUSTER) return "glass";
        if (t == SoundType.WOOL || t == SoundType.SLIME_BLOCK || t == SoundType.HONEY_BLOCK || t == SoundType.SNOW || t == SoundType.POWDER_SNOW || t == SoundType.MOSS || t == SoundType.WET_GRASS || t == SoundType.CROP) return "soft";
        if (t == SoundType.WOOD || t == SoundType.LADDER || s.is(BlockTags.MINEABLE_WITH_AXE)) return "wood";
        if (t == SoundType.SAND || t == SoundType.GRAVEL || t == SoundType.GRASS || s.is(BlockTags.MINEABLE_WITH_SHOVEL)) return "dirt";
        if (s.is(BlockTags.MINEABLE_WITH_HOE)) return "soft";
        return "stone";
    }

    /** 一个物体正蹭着的声音。 */
    private static final class Scrape {
        Sounds.Playing sound;
        String family;
        double power, speed;
        int seen;
        Vec3 at;
        ServerLevel level;
        BlockState on;
    }

    private final Map<RigidBody, Scrape> scrapes = new HashMap<>();

    private void rub(Bodies.Rub r) {
        RigidBody b = r.a() != null ? r.a() : r.b();
        if (VOLUME.get(this) <= 0 || !b.active()) return;
        Vec3 out = r.a() != null ? r.normal().scale(-1) : r.normal();
        Scrape s = scrapes.computeIfAbsent(b, k -> new Scrape());
        int now = r.level().getServer().getTickCount();
        if (s.seen != now) s.power = 0;
        s.seen = now;
        if (r.power() > s.power || s.family == null) {
            s.on = made(b, r.at().add(out.scale(-0.2)));
            s.at = r.at();
            s.level = r.level();
            s.speed = b.velocity().length();
        }
        s.power += r.power();
    }

    /** 蹭着的声音跟着使多大劲、滑多快变；停下几刻就收。金属蹭得狠冒火星。 */
    @Update(interval = 1)
    public void scraping(MinecraftServer server) {
        if (scrapes.isEmpty()) return;
        int now = server.getTickCount();
        scrapes.entrySet().removeIf(e -> {
            Scrape s = e.getValue();
            boolean gone = !e.getKey().active() || now - s.seen > 8;
            if (gone) {
                if (s.sound != null) s.sound.stop();
                return true;
            }
            String f = family(s.on);
            if (!f.equals(s.family)) {
                if (s.sound != null) s.sound.stop();
                s.family = f;
                s.sound = null;
            }
            double p = now - s.seen > 2 ? 0 : Math.min(1, Math.log10(1 + s.power / 6) / 2.5) * VOLUME.get(this);
            if (s.sound == null) {
                if (p < 0.04) return false;
                s.sound = Sounds.attach(e.getKey(), "gdynworld:scrape/" + f);
            }
            s.sound.param("power", p).param("speed", s.speed);
            boolean metal = f.equals("metal"), stone = f.equals("stone") && s.speed > 9;
            if (p > 0.35 && (metal && now % 3 == 0 || stone && now % 6 == 0)) com.gaodynasty.gdynworld.api.script.Vfx.play("gdynworld:sparks", com.gaodynasty.gdynworld.api.script.Vfx.args(s.level).at(s.at));
            // 蹭着的那一点自己亮一下，跟着接触点走
            if (p > 0.3 && (metal || stone) && now % 2 == 0) com.gaodynasty.gdynworld.api.script.Shaders.at(s.level, s.at, "gdynworld:contact_glow",
                    com.gaodynasty.gdynworld.api.script.Shaders.billboard((float) (0.5 + p * (metal ? 1 : 0.6))).ticks(5).color(p > 0.7 ? 0xFF7A26 : 0xB04A14));
            return false;
        });
    }

    @Override
    public void onDetach(MinecraftServer server) {
        scrapes.values().forEach(s -> {
            if (s.sound != null) s.sound.stop();
        });
        scrapes.clear();
    }

    /** 比这慢的磕碰只掉漆，格/秒。 */
    private static final double FIRM = 4;

    /** 模型外壳撞凹：按两边轻的那个的速度变化算深浅，撞上硬的更深。只改画面。 */
    private static final String PLASTIC = "core:plasticParts";

    /** Server thread. Register an opt-in box part. Pass zero radius to remove its rule.
     * Radius and minimum thickness are in blocks, yield speed in blocks/s of impulse per mass. */
    public static void plastic(RigidBody body,String part,double radius,double minimum,double yieldSpeed) {
        if (part.isEmpty() || !(radius>=0 && minimum>=.001 && yieldSpeed>=0
                && Double.isFinite(radius+minimum+yieldSpeed))) throw new IllegalArgumentException("Invalid plastic part");
        var rules=body.data().getCompound(PLASTIC);
        if (radius==0) rules.remove(part);
        else {
            if (!body.parts().contains(part) || radius<.001) throw new IllegalArgumentException("Unknown part or invalid radius");
            var rule=new net.minecraft.nbt.CompoundTag();
            rule.putDouble("radius",radius);
            rule.putDouble("minimum",minimum);
            rule.putDouble("yield",yieldSpeed);
            rules.put(part,rule);
        }
        if (rules.isEmpty()) body.data().remove(PLASTIC);
        else body.data().put(PLASTIC,rules);
    }

    private void dent(RigidBody.Hit h) {
        double times = DENTS.get(this);
        if (times <= 0) return;
        RigidBody b = h.body();
        for (var p : b.pieces()) if (!p.get(p.cellAt(h.point().add(h.normal().scale(0.2)))).isAir()) return;   // 撞的是身上的方块，不是外壳
        double small = h.other() == null ? b.mass() : Math.min(b.mass(), h.other().mass()), over = h.impulse() / small - FIRM;
        if (b.hasData(PLASTIC)) {
            String part=b.partAt(h.point());
            var rules=b.data().getCompound(PLASTIC);
            if (rules.contains(part)) {
                var rule=rules.getCompound(part);
                double radius=rule.getDouble("radius"), minimum=rule.getDouble("minimum");
                double travel=Math.min(.45,(h.impulse()/small-rule.getDouble("yield"))*.022*times);
                if (travel>=.01 && radius>=.001 && minimum>=.001 && h.normal().lengthSqr()>.5)
                    b.indent(part,h.point(),h.normal(),radius,travel,minimum);
                return;
            }
        }
        if (over <= 0) return;
        BlockState hit = h.other() != null ? made(h.other(), h.point().subtract(h.normal().scale(0.2))) : b.level().getBlockState(BlockPos.containing(h.point().subtract(h.normal().scale(0.2))));
        double hard = hit.isAir() ? 1 : Math.clamp(0.3 + hit.getDestroySpeed(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO) * 0.5, 0.3, 1);
        double depth = Math.min(0.45, over * 0.022 * Math.sqrt(Math.min(1, small)) * hard * times);
        if (depth < 0.02) return;
        b.dent(h.point(), h.normal(), Math.min(1.4, 0.35 + depth * 2), depth);
    }

    private record Crack(BlockPiece piece, List<BlockPos> cells, int id) {}

    /** 正裂着的，和画在哪几格上。 */
    private final Map<RigidBody, Crack> cracked = new HashMap<>();
    private int next;

    /** 快断了：裂纹走原版挖方块的那一套，所以什么方块都有；越吃紧裂得越深、响得越勤。 */
    @Update(interval = 4)
    public void strain(MinecraftServer server) {
        cracked.entrySet().removeIf(e -> {
            RigidBody b = e.getKey();
            if (b.active() && b.stress() > WARN - 0.05 && CRACKS.get(this) > 0) return false;
            clear(e.getValue());
            return true;
        });
        if (CRACKS.get(this) <= 0) return;
        for (ServerLevel level : server.getAllLevels()) for (RigidBody b : Bodies.near(level, Vec3.ZERO, 1e9)) {
            if (!b.active() || b.asleep()) continue;
            double stress = b.stress();
            if (!(stress >= WARN)) continue;
            Vec3 at = b.weakest();
            if (at != null) show(level, b, at, Math.min(1, (stress - WARN) / (1 - WARN)));
        }
    }

    private void show(ServerLevel level, RigidBody b, Vec3 at, double bad) {
        BlockPiece piece = null;
        List<BlockPos> cells = new ArrayList<>();
        for (var p : b.pieces()) {
            BlockPos c = p.cellAt(at);
            for (BlockPos n : BlockPos.betweenClosed(c.offset(-2, -2, -2), c.offset(2, 2, 2)))
                if (!p.get(n).isAir() && p.world(n).distanceTo(at) < 1.6) cells.add(n.immutable());
            if (cells.isEmpty()) continue;
            piece = p;
            break;
        }
        if (piece == null) return;
        Crack old = cracked.get(b);
        if (old != null && (old.piece != piece || !old.cells.equals(cells))) clear(old);
        if (old == null || old.piece != piece || !old.cells.equals(cells)) cracked.put(b, old = new Crack(piece, cells, -1000 - (next = (next + 1) % 100000) * 64));
        int stage = (int) Math.round(1 + bad * 8);
        for (int i = 0; i < Math.min(60, cells.size()); i++) piece.level().destroyBlockProgress(old.id - i, piece.at(cells.get(i)), stage);
        var random = level.random;
        BlockState what = piece.get(cells.get(random.nextInt(cells.size())));
        level.sendParticles(new BlockParticleOption(ParticleTypes.FALLING_DUST, what), at.x, at.y - 0.3, at.z, (int) Math.ceil((1 + bad * 5) * CRACKS.get(this)), 0.6, 0.3, 0.6, 0);
        if (random.nextDouble() > 0.15 + bad * 0.35) return;
        Sounds.emit(level, at, "gdynworld:creak/" + family(what)).param("strain", bad).volume(VOLUME.get(this));
    }

    private static void clear(Crack c) {
        if (!c.piece.body().active() || !c.piece.body().pieces().contains(c.piece)) return;   // 那一片已经整个没了
        for (int i = 0; i < Math.min(60, c.cells.size()); i++) c.piece.level().destroyBlockProgress(c.id - i, c.piece.at(c.cells.get(i)), -1);
    }

    /** 断开：整个断面上那种方块碎掉的声音、碎屑和灰，压断的更猛。 */
    private void split(Bodies.Split s) {
        Crack old = cracked.remove(s.from());
        if (old != null) clear(old);
        if (!s.from().active() || !s.to().active()) return;   // 刚断就又没了：炸光了、被收走了
        ServerLevel level = s.from().level();
        Vec3 p = s.at();
        BlockState what = made(s.to(), p);
        if (what.isAir()) what = made(s.from(), p);
        if (what.isAir()) return;
        double loud = VOLUME.get(this), size = Math.min(3, 0.6 + Math.cbrt(s.to().mass()) * 0.25);
        if (loud > 0) Sounds.emit(level, p, "gdynworld:break/" + family(what)).param("size", s.overloaded() ? size : size * 0.4).volume(loud);
        double much = CRACKS.get(this);
        if (much <= 0) return;
        record Face(Vec3 at, Vec3 out, BlockState what) {}
        List<Face> faces = new ArrayList<>();
        for (var a : s.to().pieces()) a.each((cell, state) -> {
            Vec3 c = a.world(cell);
            if (c.distanceToSqr(p) > 24 * 24) return;
            for (Direction d : Direction.values()) {
                if (!a.get(cell.relative(d)).isAir()) continue;
                Vec3 out = a.direction(d);
                for (var b : s.from().pieces()) if (!b.get(b.cellAt(c.add(out))).isAir()) faces.add(new Face(c.add(out.scale(0.5)), out, state));
            }
        });
        if (faces.isEmpty()) faces.add(new Face(p, Vec3.ZERO, what));
        int each = (int) Math.ceil(Math.clamp((s.overloaded() ? 320.0 : 80.0) / faces.size(), 1, s.overloaded() ? 45 : 12) * much);
        Collections.shuffle(faces);
        for (Face f : faces.subList(0, Math.min(200, faces.size()))) {
            // 断面朝哪边就往旁边散，不往方块里钻
            double x = 0.45 * (1 - Math.abs(f.out.x)) + 0.05, y = 0.45 * (1 - Math.abs(f.out.y)) + 0.05, z = 0.45 * (1 - Math.abs(f.out.z)) + 0.05;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, f.what), f.at.x, f.at.y, f.at.z, each, x, y, z, 0.2);
            if (!s.overloaded()) continue;
            level.sendParticles(new BlockParticleOption(ParticleTypes.DUST_PILLAR, f.what), f.at.x, f.at.y, f.at.z, (int) Math.ceil(each / 4.0), x, y, z, 0.05);
            if (level.random.nextInt(faces.size()) < 10 * much) chunk(level, f.what, f.at, f.out);
            if (level.random.nextInt(faces.size()) < 14) level.sendParticles(ParticleTypes.POOF, f.at.x, f.at.y, f.at.z, 2, x, y, z, 0.03);
        }
    }

    /** 崩下来的一小块，只有样子。 */
    private static void chunk(ServerLevel level, BlockState what, Vec3 at, Vec3 out) {
        var r = level.random;
        Decor.block(what).size(0.12 + r.nextDouble() * 0.2, 0.1 + r.nextDouble() * 0.15, 0.12 + r.nextDouble() * 0.2).life(100 + r.nextInt(100))
                .velocity(out.scale(2).add(r.nextGaussian() * 2, 1.5 + r.nextDouble() * 3, r.nextGaussian() * 2), new Vec3(r.nextGaussian() * 8, r.nextGaussian() * 8, r.nextGaussian() * 8))
                .spawn(level, at);
    }

    /** 这一点是什么做的：方块看方块，贴方块外观的看外观，模型当铁的。 */
    private static BlockState made(RigidBody b, Vec3 at) {
        for (var p : b.pieces()) {
            BlockState s = p.get(p.cellAt(at));
            if (!s.isAir()) return s;
        }
        return b.block() != null ? b.block() : b.pieces().isEmpty() || !b.parts().isEmpty() ? Blocks.IRON_BLOCK.defaultBlockState() : b.pieces().get(0).get(BlockPos.ZERO);
    }

    /**
     * 撞伤、夹伤一个算法：只看迎着接触面的速度，慢的不疼；碰到的越软越不疼；轻的东西撞不疼。
     * 连着撞几下由原版的无敌时间合并，只算最狠的一下。
     */
    private void blow(Bodies.Blow r) {
        LivingEntity who = r.victim();
        RigidBody by = r.body();
        double over = Math.max(0, r.speed() - SAFE.get(this)), heavy = by == null ? 1 : Math.min(1, by.mass() / 2);
        // 夹住了躲不开，很慢也疼，看压过来的东西多重
        double squeeze = r.pinned() && by != null ? Math.min(6, by.mass() / 8 * (0.3 + r.speed())) : 0;
        float damage = (float) ((over * heavy + squeeze) * r.hard() * DAMAGE.get(this));
        if (over <= 0 && damage < 0.5F) return;
        ServerLevel level = (ServerLevel) who.level();
        var type = r.pinned() ? DamageTypes.CRAMMING : DamageTypes.FLY_INTO_WALL;
        var source = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(type), by == null ? null : driver(by));
        if (damage > 0.5F && !who.hurt(source, damage)) return;   // 刚撞过，还在无敌时间里
        if (over <= 0) return;
        // 贴着的那几刻都会来，只补到该有的速度，不一刻一刻叠上去
        Vec3 way = new Vec3(r.push().x, Math.max(r.push().y, 0), r.push().z), now = who.getDeltaMovement();
        double want = Math.min(1.5, r.speed() * 0.05) * heavy * KNOCKBACK.get(this) * (by == null ? 0.2 : 1), lift = by == null ? 0 : Math.min(0.4, over * 0.03 * heavy);
        int tick = level.getServer().getTickCount();
        if (tick - flung.getOrDefault(who, -100) < 10) return;
        flung.put(who, tick);
        Vec3 fly = way.scale(Math.max(0, want - now.dot(way)));
        who.push(fly.x, Math.max(fly.y, Math.max(0, lift - now.y)), fly.z);
        who.hurtMarked = true;
        if (who instanceof net.minecraft.server.level.ServerPlayer p && damage > 2) com.gaodynasty.gdynworld.api.script.Hud.shake(level, p.position(), 2, Math.min(8, damage), 0.35);
        level.playSound(null, r.point().x, r.point().y, r.point().z, net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.NEUTRAL, (float) (0.8 * VOLUME.get(this)), 0.7F);
    }

    /** 谁在开，死亡信息和仇恨算他的。 */
    private static LivingEntity driver(RigidBody b) {
        for (var p : b.level().players()) if (Seats.of(p) == b) return p;
        return null;
    }
}
