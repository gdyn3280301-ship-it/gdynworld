package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.script.client.ClientDelta;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientInstances;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.gaodynasty.lordera.creation.block.IndustrialMachines;
import com.gaodynasty.lordera.creation.block.KineticSpinState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import com.gaodynasty.gdynworld.api.script.WorldCache;
import com.gaodynasty.gdynworld.api.script.WorldIndex;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 机械传动件单通道 BakedModel 3D 旋转渲染器（Create 同款 PoseStack 绕轴旋转，完整 6 面实体光照，零穿模零重影）。
 */
@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
public final class KineticRenderer {
    private static final ModelResourceLocation SHAFT_MODEL =
            ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "block/kinetic_shaft_item"));
    private static final ModelResourceLocation COG_MODEL =
            ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "block/cogwheel_item"));
    private static final ModelResourceLocation LARGE_COG_MODEL =
            ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "block/large_cogwheel_item"));
    private static final ModelResourceLocation MOTOR_SHAFT_MODEL =
            ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "block/creative_motor_shaft"));

    private record LocalPart(BlockPos pos, Direction facing, int kind) {}

    private static final long START_NANOS = System.nanoTime();
    private static List<LocalPart> cachedParts = List.of();
    private static final Map<Long,WorldCache<List<LocalPart>>> columns = new HashMap<>();
    private static long lastScanMs, lastLightMs;
    private static int centerX,centerZ;
    private static ClientEvents.Registration spinEvents;

    private KineticRenderer() {}

    private static final class Group {
        final ClientInstances.Batch batch;
        final ArrayList<ClientInstances.Handle> rows=new ArrayList<>();
        int used;
        boolean fallback;
        Group(String path) {
            batch=ClientInstances.create(CreationExpansion.MOD_ID+":block/"+path)
                    .shader(CreationExpansion.MOD_ID+":kinetic").floatsPerInstance(4).build();
        }
        void add(LocalPart part,int light,double speed,double epoch) {
            BlockPos p=part.pos;
            double x=p.getX()+.5, y=p.getY()+.5, z=p.getZ()+.5;
            if (used==rows.size()) rows.add(batch.add(x,y,z,light));
            int axis;
            if (part.kind==2) {
                axis=switch (part.facing) {
                    case UP -> 0; case EAST -> 1; case SOUTH -> 2;
                    case DOWN -> 3; case NORTH -> 4; case WEST -> 5;
                };
                if (part.facing.getAxisDirection()==Direction.AxisDirection.NEGATIVE) speed=-speed;
            } else axis=switch (part.facing.getAxis()) { case X -> 1; case Z -> 2; case Y -> 0; };
            rows.get(used++).position(x,y,z).light(light).data(0,axis,(float)speed,
                    (float)((epoch*speed)%(2*Math.PI)),0);
        }
        void draw(Vec3 camera,org.joml.Matrix4fc vp,double time) {
            if (refreshRows) while(rows.size()>used) rows.removeLast().remove();
            fallback=false;
            batch.draw(camera,vp,time,()->fallback=true);
            used=0;
        }
    }

    private static ClientLevel scene;
    private static long speedVersion;
    private static boolean refreshRows=true;
    private static double lastEpoch=-1;
    private static Group[] groups;
    private static final org.joml.Matrix4f viewProjection=new org.joml.Matrix4f();

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { reset(); }

    private static void reset() {
        if (spinEvents!=null) spinEvents.close();
        spinEvents=null;
        if (groups!=null) for (Group g:groups) g.batch.close();
        groups=null;
        cachedParts=List.of();
        scene=null;
        KineticSpinState.update(Map.of(),List.of());
        columns.values().forEach(WorldCache::close);
        columns.clear();
        lastScanMs=lastLightMs=0;
        refreshRows=true;
    }

    private static boolean valid(LocalPart lp,ClientLevel level,Block shaft,Block cog,Block large,Block motor) {
        Block expected=lp.kind==0 ? shaft : lp.kind==1 ? cog : lp.kind==3 ? large : motor;
        return level.getBlockState(lp.pos).is(expected);
    }

    private static void ensureSubscribed() {
        if (spinEvents==null || !spinEvents.active())
            spinEvents=ClientEvents.on("lordera_creation:kinetic_spin", KineticRenderer::onSpinPacket);
    }

    private static void onSpinPacket(ScriptEvents.Data data) {
        refreshRows=true;
        int n = data.tag().getInt("n");
        if (n <= 0) {
            KineticSpinState.update(Map.of(), List.of());
            return;
        }
        int[] packed = data.tag().getIntArray("nodes");
        Map<BlockPos, Double> wMap = new HashMap<>(n);
        List<KineticSpinState.BodySpin> bList = new ArrayList<>();
        for (int i = 0; i + 4 < packed.length && (wMap.size() + bList.size()) < n; i += 5) {
            Vec3 c = new Vec3(packed[i] / 100.0, packed[i + 1] / 100.0, packed[i + 2] / 100.0);
            int meta = packed[i + 3];
            boolean onBody = (meta & 0x100) != 0;
            int kind = (meta >> 4) & 0xF;
            Direction dir = Direction.from3DDataValue(meta & 0xF);
            double rad = packed[i + 4] / 1000.0;
            if (onBody) bList.add(new KineticSpinState.BodySpin(c, dir, kind, rad));
            else wMap.put(BlockPos.containing(c), rad);
        }
        KineticSpinState.update(wMap, bList);
    }

    @EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModBusEvents {
        @SubscribeEvent
        public static void onRegisterModels(ModelEvent.RegisterAdditional event) {
            event.register(SHAFT_MODEL);
            event.register(COG_MODEL);
            event.register(LARGE_COG_MODEL);
            event.register(MOTOR_SHAFT_MODEL);
        }
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return;

        if (scene!=level) { reset(); scene=level; }
        ensureSubscribed();
        long revision=ClientDelta.version("lordera_creation:shaft_speed");
        if (revision!=speedVersion) { speedVersion=revision; refreshRows=true; }
        refreshLocalParts(level, mc.player.blockPosition());
        List<KineticSpinState.BodySpin> bodySpins = KineticSpinState.bodySpins();
        if (cachedParts.isEmpty() && groups!=null) {
            for (Group group:groups) group.batch.close();
            groups=null;
        }
        if (cachedParts.isEmpty() && bodySpins.isEmpty()) return;

        var modelMgr = mc.getModelManager();
        BakedModel shaftM = modelMgr.getModel(SHAFT_MODEL);
        BakedModel cogM = modelMgr.getModel(COG_MODEL);
        BakedModel largeCogM = modelMgr.getModel(LARGE_COG_MODEL);
        BakedModel motorM = modelMgr.getModel(MOTOR_SHAFT_MODEL);

        PoseStack pose = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType rt = Sheets.cutoutBlockSheet();

        ModelBlockRenderer renderer = mc.getBlockRenderer().getModelRenderer();

        double elapsedSec = (System.nanoTime() - START_NANOS) * 1e-9;
        final double TWO_PI = Math.PI * 2.0;
        Block shaftB = IndustrialMachines.KINETIC_SHAFT.get();
        Block cogB = IndustrialMachines.COGWHEEL.get();
        Block largeCogB = IndustrialMachines.LARGE_COGWHEEL.get();
        Block motorB = IndustrialMachines.CREATIVE_MOTOR.get();

        boolean fallback=false;
        if (!cachedParts.isEmpty()) {
            if (groups==null) groups=new Group[]{new Group("kinetic_shaft_item"),new Group("cogwheel_item"),
                    new Group("creative_motor_shaft"),new Group("large_cogwheel_item")};
            double epoch=Math.floor(elapsedSec/256)*256;
            if (epoch!=lastEpoch) refreshRows=true;
            for (Group group:groups) group.used=0;
            if (refreshRows) for (LocalPart lp:cachedParts) {
                if (!valid(lp,level,shaftB,cogB,largeCogB,motorB)) continue;
                groups[lp.kind].add(lp,LevelRenderer.getLightColor(level,lp.pos),ClientDelta.get("lordera_creation:shaft_speed",lp.pos,0,0),epoch);
            }
            viewProjection.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
            for (Group group:groups) {
                group.draw(cam,viewProjection,elapsedSec-epoch);
                fallback |= group.fallback;
            }
            refreshRows=false;
            lastEpoch=epoch;
        }
        if (!fallback && bodySpins.isEmpty()) return;
        VertexConsumer vc=buffers.getBuffer(rt);
        if (fallback) for (LocalPart lp : cachedParts) {
            if (!groups[lp.kind].fallback) continue;
            BlockState st = level.getBlockState(lp.pos);
            Block expected = lp.kind == 0 ? shaftB : (lp.kind == 1 ? cogB : (lp.kind == 3 ? largeCogB : motorB));
            // 破坏瞬间立即停止渲染，彻底消除 500ms 残影延迟
            if (!st.is(expected)) continue;
            BakedModel model = lp.kind == 0 ? shaftM : (lp.kind == 1 ? cogM : (lp.kind == 3 ? largeCogM : motorM));
            double speed = ClientDelta.get("lordera_creation:shaft_speed",lp.pos,0,0);
            // 必须先在 double 空间对 2π 取模再转 float，避免 System.nanoTime() 过大导致 float 尾数精度塌陷成 7° 一跳的卡顿假象！
            float angle = (float) ((elapsedSec * speed) % TWO_PI);
            int light = LevelRenderer.getLightColor(level, lp.pos);
            drawRotatedModel(pose, vc, renderer, st, model, Vec3.atCenterOf(lp.pos), cam, lp.facing, lp.kind, angle, light);
        }

        for (KineticSpinState.BodySpin bs : bodySpins) {
            BakedModel model = bs.kind() == 0 ? shaftM : (bs.kind() == 1 ? cogM : bs.kind()==3 ? largeCogM : motorM);
            BlockState st = (bs.kind() == 0 ? IndustrialMachines.KINETIC_SHAFT
                    : (bs.kind() == 1 ? IndustrialMachines.COGWHEEL : bs.kind()==3 ? IndustrialMachines.LARGE_COGWHEEL : IndustrialMachines.CREATIVE_MOTOR)).get().defaultBlockState();
            float angle = (float) ((elapsedSec * bs.signedRad()) % TWO_PI);
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(bs.center()));
            drawRotatedModel(pose, vc, renderer, st, model, bs.center(), cam, bs.facing(), bs.kind(), angle, light);
        }

        buffers.endBatch(rt);
    }

    private static void drawRotatedModel(PoseStack pose, VertexConsumer vc, ModelBlockRenderer renderer,
                                         BlockState state, BakedModel model, Vec3 center, Vec3 cam,
                                         Direction facing, int kind, float spinRad, int light) {
        pose.pushPose();
        pose.translate(center.x - cam.x, center.y - cam.y, center.z - cam.z);

        // 对称轴/齿轮统一按正轴对齐，避免朝向正反导致视觉反转；马达输出轴按实际 facing 伸出并校正旋向
        if (kind == 2) {
            switch (facing) {
                case DOWN -> pose.mulPose(Axis.XP.rotationDegrees(180.0F));
                case NORTH -> pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
                case SOUTH -> pose.mulPose(Axis.XP.rotationDegrees(90.0F));
                case EAST -> pose.mulPose(Axis.ZP.rotationDegrees(-90.0F));
                case WEST -> pose.mulPose(Axis.ZP.rotationDegrees(90.0F));
                case UP -> {}
            }
            float dirSpin = facing.getAxisDirection() == Direction.AxisDirection.NEGATIVE ? -spinRad : spinRad;
            pose.mulPose(Axis.YP.rotation(dirSpin));
        } else {
            switch (facing.getAxis()) {
                case X -> pose.mulPose(Axis.ZP.rotationDegrees(-90.0F));
                case Z -> pose.mulPose(Axis.XP.rotationDegrees(90.0F));
                case Y -> {}
            }
            pose.mulPose(Axis.YP.rotation(spinRad));
        }
        pose.translate(-0.5, -0.5, -0.5);

        renderer.renderModel(pose.last(), vc, state, model, 1.0F, 1.0F, 1.0F, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }

    private static void refreshLocalParts(ClientLevel level, BlockPos center) {
        long now = net.minecraft.Util.getMillis();
        int cx=center.getX()>>4, cz=center.getZ()>>4;
        boolean moved=columns.isEmpty() || cx!=centerX || cz!=centerZ;
        if (!moved && now-lastScanMs<100) return;
        lastScanMs=now;
        if (moved) {
            centerX=cx;
            centerZ=cz;
            columns.entrySet().removeIf(e -> {
                if (Math.abs(ChunkPos.getX(e.getKey())-cx)<=2 && Math.abs(ChunkPos.getZ(e.getKey())-cz)<=2)
                    return false;
                e.getValue().close();
                return true;
            });
            for (int x=cx-2;x<=cx+2;x++) for (int z=cz-2;z<=cz+2;z++) {
                long key=ChunkPos.asLong(x,z);
                if (columns.containsKey(key)) continue;
                AABB bounds=new AABB(x*16,level.getMinBuildHeight(),z*16,
                        x*16+16,level.getMaxBuildHeight(),z*16+16);
                columns.put(key,WorldCache.watch(level,bounds,()->scan(level,bounds)));
            }
        }
        boolean changed=moved;
        for (var column:columns.values()) {
            long before=column.version();
            column.get();
            changed |= before!=column.version();
        }
        if (changed) {
            List<LocalPart> found=new ArrayList<>();
            for (var column:columns.values()) found.addAll(column.get());
            cachedParts=found;
            refreshRows=true;
        }
        // Lighting can change independently of block states.
        if (now-lastLightMs>=500) { refreshRows=true; lastLightMs=now; }
    }

    private static final WorldIndex.Key ROTATING = WorldIndex.match(s ->
            s.is(IndustrialMachines.KINETIC_SHAFT.get()) || s.is(IndustrialMachines.COGWHEEL.get())
            || s.is(IndustrialMachines.LARGE_COGWHEEL.get()) || s.is(IndustrialMachines.CREATIVE_MOTOR.get()));

    private static List<LocalPart> scan(ClientLevel level,AABB bounds) {
        Block shaft=IndustrialMachines.KINETIC_SHAFT.get();
        Block cog=IndustrialMachines.COGWHEEL.get();
        Block large=IndustrialMachines.LARGE_COGWHEEL.get();
        List<LocalPart> parts=new ArrayList<>();
        WorldIndex.inBox(level,bounds,ROTATING,packed -> {
            BlockPos pos=BlockPos.of(packed);
            BlockState s=level.getBlockState(pos);
            parts.add(new LocalPart(pos,facingOf(s),s.is(shaft)?0:s.is(cog)?1:s.is(large)?3:2));
        });
        return parts;
    }

    private static Direction facingOf(BlockState st) {
        return st.hasProperty(BlockStateProperties.FACING) ? st.getValue(BlockStateProperties.FACING) : Direction.UP;
    }
}
