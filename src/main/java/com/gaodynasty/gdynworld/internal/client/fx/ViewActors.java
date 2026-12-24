package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.npc.NpcRenderer;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.*;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import java.util.*;
import java.util.function.Function;

/** Independent model instances: never invoke the main renderer, event bus or script animation callbacks. */
final class ViewActors implements AutoCloseable {
    private record Shape(ModelLayerLocation layer,Function<ModelPart,EntityModel<?>> factory) {}
    private static final Shape WIDE=new Shape(ModelLayers.PLAYER,p->new PlayerModel<>(p,false));
    private static final Shape SLIM=new Shape(ModelLayers.PLAYER_SLIM,p->new PlayerModel<>(p,true));
    private static final Map<EntityType<?>,Shape> TYPES=Map.ofEntries(
            Map.entry(EntityType.ZOMBIE,new Shape(ModelLayers.ZOMBIE,ZombieModel::new)),
            Map.entry(EntityType.SKELETON,new Shape(ModelLayers.SKELETON,SkeletonModel::new)),
            Map.entry(EntityType.CREEPER,new Shape(ModelLayers.CREEPER,CreeperModel::new)),
            Map.entry(EntityType.SPIDER,new Shape(ModelLayers.SPIDER,SpiderModel::new)),
            Map.entry(EntityType.IRON_GOLEM,new Shape(ModelLayers.IRON_GOLEM,IronGolemModel::new)),
            Map.entry(EntityType.VILLAGER,new Shape(ModelLayers.VILLAGER,VillagerModel::new)),
            Map.entry(EntityType.COW,new Shape(ModelLayers.COW,CowModel::new)),
            Map.entry(EntityType.PIG,new Shape(ModelLayers.PIG,PigModel::new)),
            Map.entry(EntityType.CHICKEN,new Shape(ModelLayers.CHICKEN,ChickenModel::new)),
            Map.entry(EntityType.BEE,new Shape(ModelLayers.BEE,BeeModel::new)),
            Map.entry(EntityType.ARMOR_STAND,new Shape(ModelLayers.ARMOR_STAND,ArmorStandModel::new)));
    private final Map<Shape,EntityModel<?>> models=new HashMap<>();
    private final Set<Object> failed=new HashSet<>();
    private final ViewMesh mesh=new ViewMesh();
    private final class Attachments implements com.gaodynasty.gdynworld.internal.client.asset.SecondaryBuffers {
        double distance;
        public double distanceSquared() { return distance; }
        public boolean fits(int vertices,int materials) { return mesh.fits(vertices,materials); }
        public ViewMesh vertices() { return mesh; }
        boolean sun;
        public boolean shadow() { return sun; }
        public void commit(ResourceLocation texture,boolean transparent,ResourceLocation mask,int glow) {
            var manager=Minecraft.getInstance().getTextureManager();
            mesh.commit(manager.getTexture(texture).getId(),transparent,distance,
                    mask==null?0:manager.getTexture(mask).getId(),glow);
        }
    }
    private final Attachments attachments=new Attachments();
    private static final EquipmentSlot[] ARMOR={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
    private final Map<ModelLayerLocation,HumanoidModel<LivingEntity>> armorModels=new HashMap<>();
    private final LivingEntity[] nearest=new LivingEntity[96];
    private final double[] distance=new double[nearest.length];

    private static Shape shape(LivingEntity e) {
        if(e instanceof AbstractClientPlayer player) return player.getSkin().model()==PlayerSkin.Model.SLIM?SLIM:WIDE;
        if(e instanceof GdynNpc npc) return !npc.modelId().isEmpty()?null:
                com.gaodynasty.gdynworld.internal.client.npc.SkinShape.slim(com.gaodynasty.gdynworld.internal.client.npc.NpcRenderer.skin(npc))?SLIM:WIDE;
        return TYPES.get(e.getType());
    }

    ViewMesh collect(Vec3 eye,FrustumIntersection frustum,boolean shadow,boolean fast,float partial,List<BlockEntity> blocks) {
        var mc=Minecraft.getInstance();
        mesh.reset();
        attachments.sun=shadow;
        int budget=(fast?32:96)*(6-RenderProfile.budget.level())/6;
        int count=0;
        for(var candidate:mc.level.entitiesForRendering()) {
            if(!(candidate instanceof LivingEntity e) || e.isRemoved() || e.isSpectator() || e.isInvisible()) continue;
            double d=e.distanceToSqr(eye);
            if(d>(shadow?48*48:80*80) || count==budget && d>=distance[count-1]) continue;
            var b=e.getBoundingBox();
            if(!shadow && b.contains(eye)) continue;
            if(!frustum.testAab((float)(b.minX-eye.x)-1,(float)(b.minY-eye.y)-1,(float)(b.minZ-eye.z)-1,
                    (float)(b.maxX-eye.x)+1,(float)(b.maxY-eye.y)+1,(float)(b.maxZ-eye.z)+1)) continue;
            if(shape(e)==null || failed.contains(e.getType())) continue;
            int i=Math.min(count,budget-1);
            while(i>0 && distance[i-1]>d) {
                distance[i]=distance[i-1];
                nearest[i]=nearest[i-1];
                i--;
            }
            nearest[i]=e;
            distance[i]=d;
            if(count<budget) count++;
        }
        for(int i=0;i<count;i++) {
            var e=nearest[i];
            nearest[i]=null;
            if(mesh.full()) continue;
            try { living(mc,e,eye,partial); }
            catch(RuntimeException ex) { skip(e.getType(),ex); }
        }
        int left=budget/2;
        for(var block:blocks) {
            if(left<=0 || mesh.full()) break;
            if(block.isRemoved() || block.getLevel()!=mc.level || failed.contains(block.getType())) continue;
            var atlas=sheet(block);
            if(atlas==null) continue;
            var p=block.getBlockPos();
            float x=(float)(p.getX()-eye.x),y=(float)(p.getY()-eye.y),z=(float)(p.getZ()-eye.z);
            if(!frustum.testAab(x-1,y-1,z-1,x+2,y+2,z+2)) continue;
            try {
                var renderer=mc.getBlockEntityRenderDispatcher().getRenderer(block);
                if(renderer==null || !renderer.getClass().getName().startsWith("net.minecraft.client.renderer.blockentity.")) continue;
                var pose=new PoseStack();
                pose.translate(x,y,z);
                renderer.render(block,partial,pose,layer->mesh,0xf000f0,OverlayTexture.NO_OVERLAY);
                mesh.commit(mc.getTextureManager().getTexture(atlas).getId());
                left--;
            } catch(RuntimeException ex) { skip(block.getType(),ex); }
        }
        return mesh;
    }

    static ResourceLocation sheet(BlockEntity block) {
        var t=block.getType();
        if(t==BlockEntityType.CHEST || t==BlockEntityType.TRAPPED_CHEST || t==BlockEntityType.ENDER_CHEST) return Sheets.CHEST_SHEET;
        if(t==BlockEntityType.BED) return Sheets.BED_SHEET;
        if(t==BlockEntityType.SHULKER_BOX) return Sheets.SHULKER_SHEET;
        return null;
    }

    private void skip(Object type,RuntimeException ex) {
        mesh.rollback();
        if(failed.add(type)) com.mojang.logging.LogUtils.getLogger().warn("Skipping secondary model {}",type,ex);
    }

    @SuppressWarnings("unchecked")
    private void living(Minecraft mc,LivingEntity e,Vec3 eye,float partial) {
        var model=(EntityModel<LivingEntity>)models.computeIfAbsent(shape(e),
                s->s.factory.apply(mc.getEntityModels().bakeLayer(s.layer)));
        var position=e.getPosition(partial).subtract(eye);
        float yaw=Mth.rotLerp(partial,e.yBodyRotO,e.yBodyRot);
        float head=Mth.wrapDegrees(Mth.rotLerp(partial,e.yHeadRotO,e.yHeadRot)-yaw);
        float pitch=Mth.lerp(partial,e.xRotO,e.getXRot());
        var pose=new PoseStack();
        pose.translate(position.x,position.y,position.z);
        pose.mulPose(Axis.YP.rotationDegrees(180-yaw));
        float scale=e.getScale()*(e instanceof AbstractClientPlayer?.9375f:1f);
        pose.scale(-scale,-scale,scale);
        pose.translate(0,-1.501,0);
        model.attackTime=e.getAttackAnim(partial);
        model.riding=e.isPassenger();
        model.young=e.isBaby();
        if(model instanceof PlayerModel<?> player) {
            player.setAllVisible(true);
            player.crouching=e.isCrouching();
            if(e instanceof AbstractClientPlayer p) {
                player.hat.visible=p.isModelPartShown(PlayerModelPart.HAT);
                player.jacket.visible=p.isModelPartShown(PlayerModelPart.JACKET);
                player.leftSleeve.visible=p.isModelPartShown(PlayerModelPart.LEFT_SLEEVE);
                player.rightSleeve.visible=p.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE);
                player.leftPants.visible=p.isModelPartShown(PlayerModelPart.LEFT_PANTS_LEG);
                player.rightPants.visible=p.isModelPartShown(PlayerModelPart.RIGHT_PANTS_LEG);
            }
        }
        float stride=model.riding?0:e.walkAnimation.position(partial)*(model.young?3:1);
        float speed=model.riding?0:Math.min(1,e.walkAnimation.speed(partial));
        if(model instanceof HumanoidModel<?> human) {
            boolean mainRight=e.getMainArm()==HumanoidArm.RIGHT;
            human.rightArmPose=armPose(mainRight?e.getMainHandItem():e.getOffhandItem());
            human.leftArmPose=armPose(mainRight?e.getOffhandItem():e.getMainHandItem());
        }
        model.prepareMobModel(e,stride,speed,partial);
        model.setupAnim(e,stride,speed,e.tickCount+partial,head,pitch);
        var texture=e instanceof GdynNpc npc?NpcRenderer.skin(npc):mc.getEntityRenderDispatcher().getRenderer(e).getTextureLocation(e);
        model.renderToBuffer(pose,mesh,0xf000f0,OverlayTexture.NO_OVERLAY);
        attachments.commit(texture);
        if(model instanceof HumanoidModel<?> human && !mesh.full()) {
            try {
                armor(mc,e,(HumanoidModel<LivingEntity>)human,pose);
                attachments.distance=position.lengthSqr();
                if(!mesh.full()) com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels.drawParts(
                        e,human,pose,attachments,0xf000f0);
                held(mc,e,human,pose,e.getMainArm(),e.getMainHandItem());
                held(mc,e,human,pose,e.getMainArm().getOpposite(),e.getOffhandItem());
            } catch(RuntimeException ex) {
                mesh.rollback();
                if(failed.add("attachments")) com.mojang.logging.LogUtils.getLogger().warn("Skipped secondary attachment",ex);
            }
        }
    }

    private static HumanoidModel.ArmPose armPose(net.minecraft.world.item.ItemStack stack) {
        return stack.isEmpty()?HumanoidModel.ArmPose.EMPTY:HumanoidModel.ArmPose.ITEM;
    }

    private void held(Minecraft mc,LivingEntity entity,HumanoidModel<?> human,PoseStack pose,
                      HumanoidArm arm,net.minecraft.world.item.ItemStack stack) {
        if(stack.isEmpty() || mesh.full()) return;
        var renderer=mc.getItemRenderer();
        var model=renderer.getModel(stack,entity.level(),entity,entity.getId());
        boolean special=model.isCustomRenderer() || stack.is(Items.TRIDENT);
        boolean left=arm==HumanoidArm.LEFT;
        var context=left?net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                        :net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        pose.pushPose();
        try {
            if(human.young) {
                pose.translate(0,.75,0);
                pose.scale(.5f,.5f,.5f);
            }
            human.translateToHand(arm,pose);
            pose.mulPose(Axis.XP.rotationDegrees(-90));
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.translate((left?-1:1)/16.0,.125,-.625);
            model.getTransforms().getTransform(context).apply(left,pose);
            pose.translate(-.5,-.5,-.5);
            if(special) {
                specialItem(mc,pose,stack);
                return;
            }
            renderer.renderModelLists(model,stack,0xf000f0,OverlayTexture.NO_OVERLAY,pose,mesh);
            attachments.commit(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
        } finally { pose.popPose(); }
    }

    private ShieldModel shield;
    private TridentModel trident;
    private final Map<Block,BlockEntity> itemBlocks=new IdentityHashMap<>();

    // Keep custom renderers out of the isolated pass. Only known vanilla texture layouts are safe.
    private void specialItem(Minecraft mc,PoseStack pose,net.minecraft.world.item.ItemStack stack) {
        int light=0xf000f0, overlay=OverlayTexture.NO_OVERLAY;
        if(stack.is(Items.SHIELD)) {
            if(shield==null) shield=new ShieldModel(mc.getEntityModels().bakeLayer(ModelLayers.SHIELD));
            pose.scale(1,-1,-1);
            var patterns=stack.getOrDefault(DataComponents.BANNER_PATTERNS,BannerPatternLayers.EMPTY);
            var dye=stack.get(DataComponents.BASE_COLOR);
            boolean decorated=dye!=null || !patterns.layers().isEmpty();
            var base=decorated?ModelBakery.SHIELD_BASE:ModelBakery.NO_PATTERN_SHIELD;
            var out=base.sprite().wrap(mesh);
            shield.handle().render(pose,out,light,overlay);
            if(decorated) {
                net.minecraft.client.renderer.blockentity.BannerRenderer.renderPatterns(pose,type->mesh,
                        light,overlay,shield.plate(),base,false,
                        dye==null?net.minecraft.world.item.DyeColor.WHITE:dye,patterns);
            } else shield.plate().render(pose,out,light,overlay);
            attachments.commit(base.atlasLocation());
        } else if(stack.is(Items.TRIDENT)) {
            if(trident==null) trident=new TridentModel(mc.getEntityModels().bakeLayer(ModelLayers.TRIDENT));
            pose.scale(1,-1,-1);
            trident.renderToBuffer(pose,mesh,light,overlay);
            attachments.commit(TridentModel.TEXTURE);
        } else if(stack.getItem() instanceof BlockItem item) {
            var block=item.getBlock();
            if(block!=Blocks.CHEST && block!=Blocks.TRAPPED_CHEST && block!=Blocks.ENDER_CHEST
                    && block.getClass()!=ShulkerBoxBlock.class && block.getClass()!=BedBlock.class) return;
            var tile=itemBlocks.computeIfAbsent(block,b->((EntityBlock)b).newBlockEntity(
                    net.minecraft.core.BlockPos.ZERO,b.defaultBlockState()));
            if(tile==null || sheet(tile)==null) return;
            var dispatcher=mc.getBlockEntityRenderDispatcher();
            var renderer=dispatcher.getRenderer(tile);
            if(renderer==null || !renderer.getClass().getName().startsWith("net.minecraft.client.renderer.blockentity.")) return;
            dispatcher.renderItem(tile,pose,type->mesh,light,overlay);
            attachments.commit(sheet(tile));
        }
    }

    private void armor(Minecraft mc,LivingEntity e,HumanoidModel<LivingEntity> body,PoseStack pose) {
        for(var slot:ARMOR) {
            var stack=e.getItemBySlot(slot);
            if(!(stack.getItem() instanceof net.minecraft.world.item.ArmorItem item) || item.getEquipmentSlot()!=slot) continue;
            boolean inner=slot==EquipmentSlot.LEGS;
            var layer=inner?ModelLayers.PLAYER_INNER_ARMOR:ModelLayers.PLAYER_OUTER_ARMOR;
            var suit=armorModels.computeIfAbsent(layer,k->new HumanoidModel<>(mc.getEntityModels().bakeLayer(k)));
            body.copyPropertiesTo(suit);
            suit.setAllVisible(false);
            switch(slot) {
                case HEAD -> suit.hat.visible=suit.head.visible=true;
                case CHEST -> suit.body.visible=suit.leftArm.visible=suit.rightArm.visible=true;
                case LEGS -> suit.body.visible=suit.leftLeg.visible=suit.rightLeg.visible=true;
                case FEET -> suit.leftLeg.visible=suit.rightLeg.visible=true;
                default -> {}
            }
            for(var material:item.getMaterial().value().layers()) {
                if(!mesh.fits(144,1)) return;
                int tint=material.dyeable()?0xff000000|net.minecraft.world.item.component.DyedItemColor.getOrDefault(stack,0xa06540):-1;
                suit.renderToBuffer(pose,mesh,0xf000f0,OverlayTexture.NO_OVERLAY,tint);
                attachments.commit(material.texture(inner));
            }
        }
    }

    @Override public void close() { mesh.close(); }
}
