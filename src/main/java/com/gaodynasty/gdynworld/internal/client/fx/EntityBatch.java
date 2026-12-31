package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import com.gaodynasty.gdynworld.internal.client.asset.GlbAttachments;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 生物、玩家、方块实体、名字、影子合着画。原版一块共享缓冲轮着用，每换一种贴图就提交一次，几百个生物就是几千次。
 * 这里按「这个对象自己画到第几层」分开攒：每个对象里换一次贴图算下一层，所有对象的第一层先画，再画第二层……
 * 所以同一个对象身上先后不变（村民的衣服盖在身体上、盔甲纹饰盖在盔甲上），不同对象的同一种贴图合成一次。
 *
 * <p>一个对象开始画半透明的东西以后，后面都算后半段，等所有对象的不透明部分画完再画，半透明后面的东西不会丢。
 * 原版单独留着缓冲的那些（箱子、告示牌、附魔光）和不能连着写的类型（拴绳）不经过这里。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class EntityBatch {
    private static final int LAYERS = 48;

    private record Pile(BufferBuilder vertices, ByteBufferBuilder memory) {}

    /** 前 {@link #LAYERS} 层是不透明的，后面是带半透明的。 */
    private static final ArrayList<Map<RenderType, Pile>> layers = new ArrayList<>();
    private static final ArrayDeque<ByteBufferBuilder> spare = new ArrayDeque<>();
    // Track only populated layers. A skin-only pass normally uses just one.
    private static final java.util.BitSet populated = new java.util.BitSet(LAYERS * 2);
    private static boolean any, entities, inside, drawing;
    private static int layer;
    @Nullable private static RenderType last;
    @Nullable private static BufferBuilder lastVertices;
    private static int asked, drawn, askedLast, drawnLast;

    static {
        for (int i = 0; i < LAYERS * 2; i++) layers.add(new LinkedHashMap<>());
    }

    private EntityBatch() {}

    /** {上一帧换了几次贴图（原版就是这么多次提交）, 实际提交几次}。 */
    public static int[] stats() {
        return new int[]{askedLast, drawnLast};
    }

    /** 正在画世界里的实体，而且用的是原版的主缓冲。 */
    public static boolean world(MultiBufferSource buffers) {
        return entities && buffers == Minecraft.getInstance().renderBuffers().bufferSource();
    }

    public static boolean attachments(MultiBufferSource buffers) {
        return inside && !drawing && world(buffers);
    }

    static boolean accepts(VertexConsumer buffer, net.minecraft.resources.ResourceLocation skin) {
        return inside && entities && !drawing && layer == 0 && lastVertices == buffer
                && last == RenderType.entityCutoutNoCull(skin);
    }

    /** 开始画世界里的一个实体或方块实体。 */
    public static void begin() {
        if (!GdynClientConfig.entityBatching() || !RenderMode.custom()) return;
        inside = true;
        layer = -1;
        last = null;
    }

    public static void end() {
        inside = false;
        last = null;
        lastVertices = null;
    }

    /** 原版主缓冲要一种贴图的缓冲时先问这里；返回 null 就照原版。 */
    @Nullable
    public static VertexConsumer buffer(MultiBufferSource.BufferSource from, Map<RenderType, ByteBufferBuilder> fixed, RenderType type) {
        if (!inside || drawing || from != Minecraft.getInstance().renderBuffers().bufferSource()) return null;
        if (type == last) return lastVertices;
        if (!type.canConsolidateConsecutiveGeometry() || !(type instanceof RenderType.CompositeRenderType) || fixed.containsKey(type)) return null;
        asked++;
        layer++;
        if (layer < LAYERS && clear(type)) layer = LAYERS;
        if (layer == LAYERS * 2) {   // 换得太多次：前面的先画掉，重新数
            flush();
            layer = LAYERS;
        }
        Pile pile = layers.get(layer).get(type);
        if (pile == null) {
            ByteBufferBuilder memory = spare.poll();
            if (memory == null) memory = new ByteBufferBuilder(1 << 16);
            layers.get(layer).put(type, pile = new Pile(new BufferBuilder(memory, type.mode(), type.format()), memory));
            populated.set(layer);
            any = true;
        }
        last = type;
        return lastVertices = pile.vertices;
    }

    private static boolean clear(RenderType type) {
        return ((RenderType.CompositeRenderType) type).state().transparencyState != RenderStateShard.NO_TRANSPARENCY;
    }

    /** 有人在画对象的中途要求马上提交（多半是刚改了渲染状态）：攒着的也得跟着画掉。 */
    public static void interrupted(MultiBufferSource.BufferSource by) {
        if (inside && (any || GlbAttachments.pending()) && !drawing && by == Minecraft.getInstance().renderBuffers().bufferSource()) flush();
    }

    public static void flush() {
        last = null;
        if (!any && !GlbAttachments.pending()) return;
        any = false;
        drawing = true;
        try {
            GlbAttachments.flush();
            NpcInstances.flush();
            for (int i = populated.nextSetBit(0); i >= 0; i = populated.nextSetBit(i + 1)) {
                var types = layers.get(i);
                for (var e : types.entrySet()) {
                    Pile pile = e.getValue();
                    var mesh = pile.vertices.build();
                    if (mesh != null) {
                        if (e.getKey().sortOnUpload()) mesh.sortQuads(pile.memory, RenderSystem.getVertexSorting());
                        e.getKey().draw(mesh);
                        drawn++;
                    }
                    spare.push(pile.memory);
                }
                types.clear();
                populated.clear(i);
            }
        } finally {
            drawing = false;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
            GlbAttachments.discard();
            entities = RenderMode.custom();
            askedLast = asked;
            drawnLast = drawn + NpcInstances.draws();
            NpcInstances.begin();
            asked = drawn = 0;
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            entities = false;
            flush();
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) flush();
    }
}
