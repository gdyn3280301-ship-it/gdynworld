package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.HumanoidArm;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.logging.LogUtils;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import java.util.Optional;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/** Render-thread value transforms. No script listener is installed on the NeoForge bus. */
@EventBusSubscriber(modid = "gdynworld", value = Dist.CLIENT)
public final class RenderHooks {
    private RenderHooks() {}

    public record Frame(Vec3 camera, float partialTick) {}
    public record Fog(Frame frame, FogRenderer.FogMode mode, FogType medium) {}
    public record Range(float near, float far, FogShape shape) {}

    public interface Binding extends AutoCloseable {
        @Override void close();
    }

    private static final List<Channel<?, ?>> channels = new ArrayList<>();
    private static int listeners;

    public enum ViewKind { MAIN, PORTAL, SHADOW }
    /** Borrowed on the render thread. Never retain the event or its matrices past this draw. */
    public record StageFrame(net.neoforged.neoforge.client.event.RenderLevelStageEvent event,
                             ViewKind view, boolean externalShaders, Vec3 camera,
                             net.minecraft.world.phys.Vec3 clipOrigin, net.minecraft.world.phys.Vec3 clipNormal) {}

    private static final Channel<StageFrame,Boolean> STAGES=new Channel<>("worldStage",Objects::nonNull);

    /** Explicit view selection keeps main-view effects out of mirrors, portals and shadow passes. */
    public static Binding stage(net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage stage,
                                ViewKind view,java.util.function.Consumer<StageFrame> draw) {
        Objects.requireNonNull(stage);
        Objects.requireNonNull(view);
        Objects.requireNonNull(draw);
        return STAGES.on((frame,value)->{
            if(frame.event().getStage()==stage && frame.view()==view) {
                var pose=frame.event().getPoseStack();
                pose.pushPose();
                try { draw.accept(frame); }
                finally { pose.popPose(); }
            }
            return value;
        });
    }

    @SubscribeEvent
    static void stageEvent(net.neoforged.neoforge.client.event.RenderLevelStageEvent event) {
        if(!STAGES.active()) return;
        boolean portal=com.gaodynasty.gdynworld.internal.client.fx.WorldView.drawing();
        ViewKind kind=RenderMode.shadowPass()?ViewKind.SHADOW:portal?ViewKind.PORTAL:ViewKind.MAIN;
        STAGES.apply(new StageFrame(event,kind,RenderMode.shaderPack(),event.getCamera().getPosition(),
                com.gaodynasty.gdynworld.internal.client.fx.WorldView.clipOrigin(),
                com.gaodynasty.gdynworld.internal.client.fx.WorldView.clipNormal()),Boolean.TRUE);
    }

    /** Render thread diagnostics. No script, callback or GL object references escape the snapshot. */
    public static java.util.Map<String,Integer> bindingCounts() {
        var result=new java.util.TreeMap<String,Integer>();
        for(var channel:channels) if(channel.active()) result.put(channel.name,channel.entries.size());
        return java.util.Map.copyOf(result);
    }

    /** Pixel offset for the main world projection. Optionally gate on a successful named output last frame. */
    public record PixelShift(float x,float y,String requireOutput) {
        public static final PixelShift ZERO=new PixelShift(0,0,null);
    }
    public static final Channel<Frame,PixelShift> PROJECTION_OFFSET=new Channel<>("projectionOffset",
            v -> Math.abs(v.x)<=1 && Math.abs(v.y)<=1);

    /**
     * 世界画在半精度浮点颜色上（RGBA16F），亮过 1 的值不丢。登记了就开，返回值不用管。登记的人要自己在
     * {@code PostStage} 8（最后一步之前）把亮度压回 0～1，引擎之后原样抄回屏幕。极佳画质、画面超过 900 万像素时开不了，
     * 着色器看 {@code FrameInfo.w}（1 = 这一帧真的是浮点）。
     */
    public static final Channel<Frame, Boolean> FLOAT_SCENE = new Channel<>("floatScene", Objects::nonNull);

    public static final Channel<Frame, Boolean> SKY = new Channel<>("sky", Objects::nonNull);
    public static final Channel<Frame, Vec3> SKY_COLOR = new Channel<>("skyColor", RenderHooks::color);
    public static final Channel<Frame, Boolean> CLOUDS = new Channel<>("clouds", Objects::nonNull);
    public static final Channel<Frame, Float> CLOUD_HEIGHT = new Channel<>("cloudHeight", Float::isFinite);
    public static final Channel<Frame, Vec3> CLOUD_COLOR = new Channel<>("cloudColor", RenderHooks::color);
    public static final Channel<Frame, Float> PRECIPITATION = new Channel<>("precipitation", v -> v >= 0 && v <= 1);
    public static final Channel<Frame, Vec3> FOG_COLOR = new Channel<>("fogColor", RenderHooks::color);
    public static final Channel<Fog, Range> FOG_RANGE = new Channel<>("fogRange",
            v -> Float.isFinite(v.near) && Float.isFinite(v.far) && v.far > v.near && v.shape != null);
    public static final Channel<Entity, Boolean> ENTITY = new Channel<>("entity", Objects::nonNull);
    /**
     * 原版光照开关：返回 false 时光照图填白，原版程序画的东西（实体、粒子、方块实体、手）不再按方块光 / 天空光和夜晚变暗，
     * 脚本在自己的地形 / 对象 / 后处理里按 {@code UV2}（原始方块光、天空光）自己算。原版雾的开关用 {@link #FOG_RANGE}
     * （把 near / far 推到很远就等于没有雾）。
     */
    public static final Channel<Frame, Boolean> VANILLA_LIGHT = new Channel<>("vanillaLight", Objects::nonNull);

    public record Layer(Entity entity, RenderLayer<?, ?> renderer) {}
    public record Hand(InteractionHand side, ItemStack stack, float partialTick, float swing, float equip) {}
    /** Translation in hand space, rotation in degrees about X/Y/Z, uniform scale. */
    public record Pose(Vec3 offset, Vec3 degrees, float scale) {
        public static final Pose IDENTITY = new Pose(Vec3.ZERO, Vec3.ZERO, 1);
    }

    /** 手的逻辑槽位见 hand.side，物理左右手见 arm。 */
    public record ArmFrame(AbstractClientPlayer player, HumanoidArm arm, Hand hand) {}

    /** 只影响第一人称。单独的 pose 仅变换替换模型，物品继续使用 HAND_POSE。 */
    public record HandAppearance(ScriptModel model, Pose pose, boolean keepItem) {
        /** 不提供模型时显式隐藏原版手臂。保留物品仍走原版使用动画。 */
        public static final HandAppearance HIDE_ARM = new HandAppearance(null, Pose.IDENTITY, true);
        public static final HandAppearance HIDE_ALL = new HandAppearance(null, Pose.IDENTITY, false);

        public HandAppearance {
            if (model != null && !model.geometry().endsWith(".glb"))
                throw new IllegalArgumentException("Expected GLB hand model");
            if (!validPose(pose)) throw new IllegalArgumentException("Invalid hand pose");
        }
    }

    public static final Channel<Frame, ResourceLocation> SUN_TEXTURE = new Channel<>("sunTexture", Objects::nonNull);
    public static final Channel<Frame, ResourceLocation> MOON_TEXTURE = new Channel<>("moonTexture", Objects::nonNull);
    public static final Channel<Frame, Float> SUN_SIZE = new Channel<>("sunSize", RenderHooks::radius);
    public static final Channel<Frame, Float> MOON_SIZE = new Channel<>("moonSize", RenderHooks::radius);
    public static final Channel<Frame, Integer> MOON_PHASE = new Channel<>("moonPhase", v -> v >= 0 && v < 8);
    public static final Channel<Frame, Float> STARS = new Channel<>("stars", v -> v >= 0 && v <= 1);
    public static final Channel<Vec3, Optional<ParticleOptions>> RAIN_HIT = new Channel<>("rainHit", Objects::nonNull);
    public static final Channel<Layer, Boolean> LIVING_LAYER = new Channel<>("livingLayer", Objects::nonNull);
    public static final Channel<Hand, Boolean> HAND = new Channel<>("hand", Objects::nonNull);
    public static final Channel<Hand, Pose> HAND_POSE = new Channel<>("handPose", RenderHooks::validPose);
    /** 空值使用原版。地图和望远镜交由原版处理。 */
    public static final Channel<ArmFrame,Optional<HandAppearance>> HAND_APPEARANCE =
            new Channel<>("handAppearance",Objects::nonNull);

    private static boolean validPose(Pose p) {
        return color(p.offset) && color(p.degrees) && p.scale > 0 && Float.isFinite(p.scale);
    }

    private static boolean radius(float value) { return value >= 0 && Float.isFinite(value); }

    private static boolean color(Vec3 v) {
        return Float.isFinite((float)v.x) && Float.isFinite((float)v.y) && Float.isFinite((float)v.z);
    }

    public static final class Channel<C,T> {
        private final String name;
        private final Predicate<T> valid;
        private List<Entry> entries = List.of();
        private boolean running;

        private Channel(String name, Predicate<T> valid) {
            this.name = name;
            this.valid = valid;
            channels.add(this);
        }

        private final class Entry implements Binding {
            final BiFunction<C,T,T> fn;
            boolean closed;
            final Class<?> owner = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.caller();
            Entry(BiFunction<C,T,T> fn) { this.fn = fn; }
            @Override public void close() {
                if (closed) return;
                closed = true;
                var next = new ArrayList<>(entries);
                next.remove(this);
                entries = List.copyOf(next);
                listeners--;
            }
        }

        /** Registration order. New registrations take effect on the next dispatch. */
        public Binding on(BiFunction<C,T,T> transform) {
            var entry = new Entry(Objects.requireNonNull(transform));
            var next = new ArrayList<>(entries);
            next.add(entry);
            entries = List.copyOf(next);
            listeners++;
            return entry;
        }

        public boolean active() { return !entries.isEmpty(); }

        /** Engine entry point. Recursive calls see the unmodified input. */
        public T apply(C context, T input) {
            if (running || entries.isEmpty()) return input;
            var snapshot = entries;
            T value = input;
            running = true;
            try {
                for (int i = 0; i < snapshot.size(); i++) {
                    var entry = snapshot.get(i);
                    if (entry.closed) continue;
                    try {
                        T next = entry.fn.apply(context, value);
                        if (next == null || !valid.test(next)) throw new IllegalArgumentException(name);
                        value = next;
                    } catch (Throwable error) {
                        entry.close();
                        LogUtils.getLogger().error("Disabled failing render hook {}", name, error);
                    }
                }
                return value;
            } finally {
                running = false;
            }
        }

        private void clear() {
            for (var entry : entries) entry.closed = true;
            entries = List.of();
        }

        private void purge(java.util.function.Predicate<Class<?>> stale) {
            for (var entry : entries) if (com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.stale(stale, entry.owner)) entry.close();
        }
    }

    /** Engine lifecycle. Old bindings cannot unregister listeners from a new script generation. */
    public static void clearAll() {
        com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.clear();
        com.gaodynasty.gdynworld.internal.client.fx.ParticlePasses.clear();
        com.gaodynasty.gdynworld.internal.client.fx.ComputePasses.clear();
        com.gaodynasty.gdynworld.internal.client.fx.ShaderPackManager.clear();
        com.gaodynasty.gdynworld.internal.client.fx.GpuRes.clear();
        com.gaodynasty.gdynworld.internal.client.fx.SceneLightTable.clear();
        for (var channel : channels) channel.clear();
        listeners = 0;
        TerrainTints.clear();
        com.gaodynasty.gdynworld.internal.client.fx.FeedbackStream.clearAll();
        com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.clear();
        com.gaodynasty.gdynworld.internal.client.fx.ViewPasses.clear();
        com.gaodynasty.gdynworld.internal.client.fx.RenderCapabilities.clear();
        com.gaodynasty.gdynworld.internal.client.fx.SpatialIndex.clear();
        com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.clear();
        com.gaodynasty.gdynworld.internal.client.fx.TerrainMaterials.clear();
        com.gaodynasty.gdynworld.internal.client.fx.TerrainAtlas.clear();
    }

    /** 引擎用：热重载只换了几个脚本时，撤掉被换掉的脚本登记的。 */
    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        com.gaodynasty.gdynworld.internal.client.fx.ShaderPackManager.purge(stale);
        purgeResources(stale);
    }

    /** 引擎用：撤掉这些脚本登记的全部渲染内容（不动光影包定义；光影包撤下时也走这里）。 */
    public static void purgeResources(java.util.function.Predicate<Class<?>> stale) {
        com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.purge(stale);
        com.gaodynasty.gdynworld.internal.client.fx.ParticlePasses.purge(stale);
        com.gaodynasty.gdynworld.internal.client.fx.ComputePasses.purge(stale);
        com.gaodynasty.gdynworld.internal.client.fx.GpuRes.purge(stale);
        com.gaodynasty.gdynworld.internal.client.fx.SceneLightTable.purge(stale);
        for (var channel : channels) channel.purge(stale);
        TerrainTints.purge(stale);
        com.gaodynasty.gdynworld.internal.client.fx.FeedbackStream.purge(stale);
        com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.purge(stale);
        com.gaodynasty.gdynworld.internal.client.fx.ViewPasses.purge(stale);
        com.gaodynasty.gdynworld.internal.client.fx.RenderCapabilities.purge(stale);
        com.gaodynasty.gdynworld.internal.client.fx.SpatialIndex.purge(stale);
        com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.purge(stale);
        com.gaodynasty.gdynworld.internal.client.fx.TerrainMaterials.purge(stale);
        com.gaodynasty.gdynworld.internal.client.fx.TerrainAtlas.purge(stale);
    }

    public static boolean enabled() { return listeners != 0 && RenderMode.custom(); }

    private static Frame frame(ViewportEvent event) {
        return new Frame(event.getCamera().getPosition(), (float)event.getPartialTick());
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    static void fogColor(ViewportEvent.ComputeFogColor event) {
        if (!FOG_COLOR.active() || !enabled()) return;
        var rgb = FOG_COLOR.apply(frame(event), new Vec3(event.getRed(), event.getGreen(), event.getBlue()));
        event.setRed((float)rgb.x);
        event.setGreen((float)rgb.y);
        event.setBlue((float)rgb.z);
    }

    @SubscribeEvent(priority = EventPriority.LOW, receiveCanceled = true)
    static void fogRange(ViewportEvent.RenderFog event) {
        if (!FOG_RANGE.active() || !enabled()) return;
        var original = new Range(event.getNearPlaneDistance(), event.getFarPlaneDistance(), event.getFogShape());
        var result = FOG_RANGE.apply(new Fog(frame(event), event.getMode(), event.getType()), original);
        if (result.equals(original)) return;
        event.setNearPlaneDistance(result.near);
        event.setFarPlaneDistance(result.far);
        event.setFogShape(result.shape);
        event.setCanceled(true);
    }
}
