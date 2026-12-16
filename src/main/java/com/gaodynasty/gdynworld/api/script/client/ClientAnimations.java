package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.NpcAnimation;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.Keyframe;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * NPC 动画全部由客户端脚本管：内核只把骨骼放回中立姿势，再按优先级从低到高一层层套脚本声明的动画。
 * <ul>
 *   <li>{@link #register}：关键帧动画（原版 {@code AnimationDefinition}）；</li>
 *   <li>{@link #registerProcedural}：程序动画（脚本自己算骨骼角度，比如原版的走路摆臂、头跟着看、挥砍）；</li>
 *   <li>{@link #addBase}：一直开着的底层（优先级最低，比如原版人形动作）；</li>
 *   <li>{@link #setDefault}：某个状态（{@code idle} 空闲、{@code walk} 走路、{@code guard} 待命、{@code pose} 摆好的姿势）用哪个；</li>
 *   <li>服务端 {@code NpcAnimation.play} 放的动作。</li>
 * </ul>
 * 每一层只写它声明的骨骼：套之前先把这些骨骼放回中立姿势，所以同一骨骼上高优先级的盖过低的，别的骨骼不受影响（进食写头和手，腿接着走）。
 * 骨骼名（{@code head}、{@code body}、{@code right_arm}、{@code left_arm}、{@code right_leg}、{@code left_leg}）第一次用时解析，之后复用。
 * 没有任何脚本注册时 NPC 就是中立姿势。
 */
public final class ClientAnimations {
    /** 程序动画拿到的这一帧的信息。 */
    public record Frame(GdynNpc npc, String state, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw,
                        float headPitch) {}

    /** 程序动画：自己设骨骼（只能写注册时声明的那些）。 */
    @FunctionalInterface
    public interface Procedural {
        void pose(PlayerModel<GdynNpc> model, Frame frame);
    }

    /** 一个注册的动画：关键帧或程序，优先级，写哪些骨骼。 */
    private record Entry(@Nullable AnimationDefinition keyframes, @Nullable Procedural procedural, int priority, Set<String> bones) {}

    private static final Map<ResourceLocation, Entry> ANIMS = new HashMap<>();
    private static final Map<String, ResourceLocation> DEFAULTS = new HashMap<>();
    private static final Set<ResourceLocation> BASES = new LinkedHashSet<>();

    private ClientAnimations() {}

    /** 注册（或替换）一个关键帧动画；写哪些骨骼由动画定义自己决定。 */
    public static void register(ResourceLocation id, AnimationDefinition definition, int priority) {
        ANIMS.put(ANIM_OWNERS.tag(id), new Entry(definition, null, priority, Set.copyOf(definition.boneAnimations().keySet())));
    }

    /** 注册（或替换）一个程序动画，声明它写哪些骨骼。 */
    public static void registerProcedural(ResourceLocation id, Set<String> bones, int priority, Procedural procedural) {
        ANIMS.put(ANIM_OWNERS.tag(id), new Entry(null, procedural, priority, Set.copyOf(bones)));
    }

    /** 一直开着的底层（每帧都套；优先级照样按注册的算）。 */
    public static void addBase(ResourceLocation id) {
        BASES.add(BASE_OWNERS.tag(id));
    }

    public static void removeBase(ResourceLocation id) {
        BASES.remove(id);
    }

    /** 状态的默认动画（{@code null} 停用）。 */
    public static void setDefault(String state, @Nullable ResourceLocation id) {
        if (id == null) {
            DEFAULTS.remove(state);
        } else {
            DEFAULTS.put(DEFAULT_OWNERS.tag(state), id);
        }
    }

    /** 引擎用：重新加载客户端脚本前清空。 */
    public static void clear() {
        ANIMS.clear();
        DEFAULTS.clear();
        BASES.clear();
        ANIM_OWNERS.clear();
        BASE_OWNERS.clear();
        DEFAULT_OWNERS.clear();
    }

    /** 引擎用：热重载只换了几个脚本时，撤掉被换掉的脚本登记的。 */
    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        ANIM_OWNERS.purge(stale, ANIMS::remove);
        BASE_OWNERS.purge(stale, BASES::remove);
        DEFAULT_OWNERS.purge(stale, DEFAULTS::remove);
    }

    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<ResourceLocation> ANIM_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey(), BASE_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();
    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<String> DEFAULT_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();

    // ---- 服务端声明的关键帧动画：按版本缓存（这次连接里），缺了只要一次 ----

    private static final Map<String, Entry> VERSIONED = new HashMap<>();
    private static final Set<String> REQUESTED = new java.util.HashSet<>();

    @Nullable
    private static Entry versioned(ResourceLocation id, int version) {
        String key = id + "#" + version;
        Entry e = VERSIONED.get(key);
        if (e == null && REQUESTED.add(key)) {   // 同一版本只要一次（多个 NPC 共用）
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(new com.gaodynasty.gdynworld.api.script.AnimationDefs.Request(id, version));
        }
        return e;
    }

    /** 引擎用：服务端发来的定义，校验后组装成原版动画定义缓存起来（之后按原来的开始刻接着放）。 */
    public static void receiveDefinition(ResourceLocation id, int version, net.minecraft.nbt.CompoundTag data) {
        try {
            float length = Math.max(1, data.getInt("length")) / 20.0F;
            var builder = AnimationDefinition.Builder.withLength(length);
            if (data.getBoolean("loop")) {
                builder.looping();
            }
            var bones = data.getCompound("bones");
            for (String bone : bones.getAllKeys()) {
                if (!Set.of("head", "body", "right_arm", "left_arm", "right_leg", "left_leg").contains(bone)) {
                    continue;   // 不认识的骨骼跳过
                }
                var channels = bones.getCompound(bone);
                for (String channel : channels.getAllKeys()) {
                    var list = channels.getList(channel, net.minecraft.nbt.Tag.TAG_COMPOUND);
                    var frames = new java.util.ArrayList<net.minecraft.client.animation.Keyframe>();
                    for (int i = 0; i < list.size(); i++) {
                        var k = list.getCompound(i);
                        float t = Math.min(k.getInt("t") / 20.0F, length);
                        float x = k.getFloat("x"), y = k.getFloat("y"), z = k.getFloat("z");
                        org.joml.Vector3f v = switch (channel) {
                            case "rotation" -> net.minecraft.client.animation.KeyframeAnimations.degreeVec(x, y, z);
                            case "position" -> net.minecraft.client.animation.KeyframeAnimations.posVec(x, y, z);
                            default -> net.minecraft.client.animation.KeyframeAnimations.scaleVec(x, y, z);
                        };
                        frames.add(new net.minecraft.client.animation.Keyframe(t, v, k.getBoolean("smooth")
                                ? net.minecraft.client.animation.AnimationChannel.Interpolations.CATMULLROM
                                : net.minecraft.client.animation.AnimationChannel.Interpolations.LINEAR));
                    }
                    if (frames.isEmpty()) {
                        continue;
                    }
                    frames.sort(java.util.Comparator.comparingDouble(net.minecraft.client.animation.Keyframe::timestamp));
                    var target = switch (channel) {
                        case "rotation" -> net.minecraft.client.animation.AnimationChannel.Targets.ROTATION;
                        case "position" -> net.minecraft.client.animation.AnimationChannel.Targets.POSITION;
                        default -> net.minecraft.client.animation.AnimationChannel.Targets.SCALE;
                    };
                    builder.addAnimation(bone, new net.minecraft.client.animation.AnimationChannel(target,
                            frames.toArray(new net.minecraft.client.animation.Keyframe[0])));
                }
            }
            AnimationDefinition def = builder.build();
            VERSIONED.put(id + "#" + version, new Entry(def, null, data.getInt("priority"), Set.copyOf(def.boneAnimations().keySet())));
        } catch (RuntimeException ex) {
            com.mojang.logging.LogUtils.getLogger().warn("Bad animation definition {} v{}", id, version, ex);
        }
    }

    /** 引擎用：断开连接、换服时清掉按版本的缓存。 */
    public static void clearVersioned() {
        VERSIONED.clear();
        REQUESTED.clear();
    }

    /** 引擎用：收到服务端同步的动作。 */
    public static void receive(int entityId, List<NpcAnimation.Playing> playing) {
        var level = Minecraft.getInstance().level;
        if (level != null && level.getEntity(entityId) instanceof net.minecraft.world.entity.LivingEntity e) {
            NpcAnimation.set(e, List.copyOf(playing));
        }
    }

    /**
     * 玩家模型用（原版 {@code setupAnim} 之后）：套服务端放的关键帧动作，原版的走路、挥手照旧在下面。
     * 套完把外层（帽子、袖子、裤子）跟着里层对齐。
     */
    public static void applyActions(PlayerModel<?> model, net.minecraft.world.entity.LivingEntity e, float ageInTicks) {
        List<NpcAnimation.Playing> playing = NpcAnimation.of(e);
        if (playing.isEmpty()) {
            return;
        }
        long now = e.level().getGameTime();
        float partial = ageInTicks - (float) Math.floor(ageInTicks);
        List<Layer> layers = new ArrayList<>();
        for (NpcAnimation.Playing p : playing) {
            Entry en = p.version() > 0 ? versioned(p.id(), p.version()) : ANIMS.get(p.id());
            if (en == null || en.keyframes() == null || p.end() >= 0 && p.end() <= now) {
                continue;
            }
            float t = (now - p.start() + partial) / 20.0F;
            if (!en.keyframes().looping() && t > en.keyframes().lengthInSeconds()) {
                continue;
            }
            layers.add(new Layer(en, t));
        }
        if (layers.isEmpty()) {
            return;
        }
        layers.sort((a, b) -> Integer.compare(a.entry().priority(), b.entry().priority()));
        @SuppressWarnings({"unchecked", "rawtypes"})
        Map<String, ModelPart> bones = bones((PlayerModel) model);
        for (Layer layer : layers) {
            sampleInto(layer, bones);
        }
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftPants.copyFrom(model.leftLeg);
        model.rightPants.copyFrom(model.rightLeg);
    }

    private static void sampleInto(Layer layer, Map<String, ModelPart> bones) {
        Entry e = layer.entry();
        for (String bone : e.bones()) {
            ModelPart part = bones.get(bone);
            if (part != null) {
                part.resetPose();
            }
        }
        float t = elapsed(e.keyframes(), layer.seconds());
        for (var bone : e.keyframes().boneAnimations().entrySet()) {
            ModelPart part = bones.get(bone.getKey());
            if (part == null) {
                continue;
            }
            for (AnimationChannel channel : bone.getValue()) {
                sample(channel, t, CACHE);
                channel.target().apply(part, CACHE);
            }
        }
    }

    // ---- 混合 ----

    private record Layer(Entry entry, float seconds) {}

    private static final Vector3f CACHE = new Vector3f();

    /**
     * 模型用：骨骼已经放回中立姿势以后调。{@code lite}（远处的渲染 LOD）时只套底层，不采样状态默认和动作。
     */
    public static void apply(PlayerModel<GdynNpc> model, Frame frame, boolean lite) {
        List<Layer> layers = new ArrayList<>();
        float seconds = frame.ageInTicks() / 20.0F;
        for (ResourceLocation id : BASES) {
            Entry e = ANIMS.get(id);
            if (e != null) {
                layers.add(new Layer(e, seconds));
            }
        }
        if (!lite) {
            ResourceLocation def = DEFAULTS.get(frame.state());
            Entry base = def != null ? ANIMS.get(def) : null;
            if (base != null && !BASES.contains(def)) {
                layers.add(new Layer(base, seconds));
            }
            GdynNpc npc = frame.npc();
            long now = npc.level().getGameTime();
            float partial = frame.ageInTicks() - (float) Math.floor(frame.ageInTicks());
            for (NpcAnimation.Playing p : NpcAnimation.of(npc)) {
                Entry e = p.version() > 0 ? versioned(p.id(), p.version()) : ANIMS.get(p.id());   // 服务端声明的按版本取（没有就要一次，先不放）
                if (e == null || p.end() >= 0 && p.end() <= now) {
                    continue;
                }
                float t = (now - p.start() + partial) / 20.0F;
                if (e.keyframes() != null && !e.keyframes().looping() && t > e.keyframes().lengthInSeconds()) {
                    continue;   // 放完了
                }
                layers.add(new Layer(e, t));
            }
        }
        if (layers.isEmpty()) {
            return;
        }
        layers.sort((a, b) -> Integer.compare(a.entry().priority(), b.entry().priority()));   // 低的先套，高的后套盖过同一骨骼
        Map<String, ModelPart> bones = bones(model);
        for (Layer layer : layers) {
            Entry e = layer.entry();
            for (String bone : e.bones()) {
                ModelPart part = bones.get(bone);
                if (part != null) {
                    part.resetPose();   // 这一层要写的骨骼先回中立姿势
                }
            }
            if (e.procedural() != null) {
                e.procedural().pose(model, frame);
                continue;
            }
            sampleInto(layer, bones);
        }
    }

    private static final Map<PlayerModel<?>, Map<String, ModelPart>> BONES = new java.util.WeakHashMap<>();

    /** 骨骼名 → 部件（第一次解析，之后复用）。 */
    public static Map<String, ModelPart> bones(PlayerModel<GdynNpc> m) {
        return BONES.computeIfAbsent(m, k -> Map.of("head", m.head, "body", m.body, "right_arm", m.rightArm, "left_arm", m.leftArm,
                "right_leg", m.rightLeg, "left_leg", m.leftLeg));
    }

    private static float elapsed(AnimationDefinition def, float seconds) {
        float len = def.lengthInSeconds();
        return def.looping() && len > 0 ? seconds % len : Math.min(seconds, len);
    }

    /** 和原版 KeyframeAnimations 一样的插值。 */
    private static void sample(AnimationChannel channel, float t, Vector3f out) {
        Keyframe[] kfs = channel.keyframes();
        int i = Math.max(0, Mth.binarySearch(0, kfs.length, idx -> t <= kfs[idx].timestamp()) - 1);
        int j = Math.min(kfs.length - 1, i + 1);
        Keyframe a = kfs[i], b = kfs[j];
        float alpha = j != i ? Mth.clamp((t - a.timestamp()) / (b.timestamp() - a.timestamp()), 0.0F, 1.0F) : 0.0F;
        b.interpolation().apply(out, alpha, kfs, i, j, 1.0F);
    }
}
