package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.asset.GlbNodes;
import com.gaodynasty.gdynworld.internal.client.asset.GlbModelLinks;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;

import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.function.Predicate;

/** 在客户端脚本 init 中绑定玩家第三人称物品和披风。左右手指身体侧，主副手由原版决定。 */
public final class GlbEquipment {
    private GlbEquipment() {}
    public enum Slot { RIGHT_HAND, LEFT_HAND, CAPE }

    private static final ScriptOwner.Tags<String> rootOwners=ScriptOwner.Tags.byKey();
    private static final java.util.Set<String> roots=new java.util.HashSet<>();

    /** 整身模型保留角色整体变换，跳过 BODY 自身的平移和旋转。只影响 BODY 挂件。 */
    public static void actorRoot(String id,boolean enabled) {
        if(id.length()>160 || !id.contains(":") || ResourceLocation.tryParse(id)==null)
            throw new IllegalArgumentException("Invalid root model ID");
        if(enabled) roots.add(rootOwners.tag(id));
        else {
            roots.remove(id);
            rootOwners.forget(id);
        }
    }
    static boolean atRoot(String id) { return !roots.isEmpty() && roots.contains(id); }

    /** 同一角色的独立模型跟随父 GLB 的动画节点。仅一层，父模型或节点缺失时回到原挂点。 */
    public static void bindModel(String child,String parent,String node) {
        bindModel(child,parent,node,0,0,0,0,0,0);
    }

    /** 父节点局部偏移（格）和 Z·Y·X 旋转（度），随后应用子模型自身的 offset/rotate/scale。 */
    public static void bindModel(String child,String parent,String node,double x,double y,double z,
                                 double rx,double ry,double rz) {
        bindModel(child,parent,new GlbAnimation.Target(node),x,y,z,rx,ry,rz);
    }
    public static void bindModel(String child,String parent,GlbAnimation.Target node,double x,double y,double z,
                                 double rx,double ry,double rz) {
        if(child.length()>160 || parent.length()>160 || !child.contains(":") || !parent.contains(":")
                || ResourceLocation.tryParse(child)==null || ResourceLocation.tryParse(parent)==null
                || node==null || !(x*x+y*y+z*z<=256*256)
                || !Double.isFinite(rx+ry+rz)) throw new IllegalArgumentException("Invalid GLB model link");
        GlbModelLinks.bind(child,parent,node,x,y,z,rx,ry,rz);
    }

    public static void unbindModel(String child) { GlbModelLinks.remove(child); }

    private record Key(String id, Slot slot) {}
    private record Binding(Key key, GlbAnimation.Target node, float x, float y, float z, Quaternionf rotation,
                           float scale, Runnable release) {
        void adjust(PoseStack pose) {
            pose.translate(x, y, z);
            pose.mulPose(rotation);
            if (scale != 1) pose.scale(scale, scale, scale);
        }
    }

    private static final ScriptOwner.Tags<Key> OWNERS = ScriptOwner.Tags.byKey();
    private static final LinkedHashMap<Key,Binding> bindings = new LinkedHashMap<>();
    private static Binding[] active = new Binding[0];
    private static final class Replacement {
        final Key key;
        final Predicate<net.minecraft.world.item.ItemStack> matches;
        long pass;
        Replacement(Key key,Predicate<net.minecraft.world.item.ItemStack> matches) {
            this.key=key; this.matches=matches;
        }
    }
    private static final ScriptOwner.Tags<Key> replacementsOwner=ScriptOwner.Tags.byKey();
    private static final LinkedHashMap<Key,Replacement> replacements=new LinkedHashMap<>();
    private static Replacement[] rules=new Replacement[0];

    /** 仅在同一玩家的本次第三人称绘制中已画出替代模型时，才隐藏匹配的原版物品。 */
    public static void hideItemWhenMounted(String id,Slot slot,Predicate<net.minecraft.world.item.ItemStack> matches) {
        if(slot==null || slot==Slot.CAPE || matches==null || !id.contains(":") || ResourceLocation.tryParse(id)==null)
            throw new IllegalArgumentException("Invalid hand replacement");
        var key=new Key(id,slot);
        replacements.put(replacementsOwner.tag(key),new Replacement(key,matches));
        rules=replacements.values().toArray(Replacement[]::new);
    }
    static void drawn(LivingEntity entity,String id) {
        for(var rule:rules) if(rule.key.id.equals(id)) rule.pass=GlbNodes.pass(entity);
    }
    public static boolean hide(LivingEntity entity,Slot slot,net.minecraft.world.item.ItemStack item) {
        if(rules.length==0) return false;
        long pass=GlbNodes.pass(entity);
        if(pass==0) return false;
        for(var rule:rules) if(rule.key.slot==slot && rule.pass==pass) {
            try {
                if(rule.matches.test(item.copy())) return true;
            } catch(RuntimeException e) {
                removeRule(rule.key);
                com.mojang.logging.LogUtils.getLogger().error("Disabled hand replacement {}",rule.key.id,e);
            }
        }
        return false;
    }
    private static void removeRule(Key key) {
        replacementsOwner.forget(key);
        replacements.remove(key);
        rules=replacements.values().toArray(Replacement[]::new);
    }

    public static void bind(String id, Slot slot, String node) {
        bind(id, slot, node, 0, 0, 0, 0, 0, 0, 1);
    }

    /** 在 GLB 节点局部空间按格偏移，旋转为角度（Z·Y·X）。同 ID 同槽位替换。 */
    public static void bind(String id, Slot slot, String node, double x, double y, double z,
                            double rx, double ry, double rz, double scale) {
        bind(id,slot,new GlbAnimation.Target(node),x,y,z,rx,ry,rz,scale);
    }
    public static void bind(String id, Slot slot, GlbAnimation.Target node, double x, double y, double z,
                            double rx, double ry, double rz, double scale) {
        if (id.length() > 160 || !id.contains(":") || ResourceLocation.tryParse(id) == null ||
                node==null || !(scale >= .001 && scale <= 64) ||
                !(x*x + y*y + z*z <= 256*256) || !Double.isFinite(rx + ry + rz))
            throw new IllegalArgumentException("Invalid GLB equipment binding");
        var key = new Key(id, Objects.requireNonNull(slot));
        var rotation = new Quaternionf().rotationZYX((float)Math.toRadians(rz % 360),
                (float)Math.toRadians(ry % 360), (float)Math.toRadians(rx % 360));
        var releases=new Runnable[node.names().size()];
        for(int i=0;i<releases.length;i++) releases[i]=GlbNodes.request(id,node.names().get(i));
        var binding = new Binding(key, node, (float)x, (float)y, (float)z, rotation,
                (float)scale, ()->{ for(var release:releases) release.run(); });
        var old = bindings.put(OWNERS.tag(key), binding);
        if (old != null) old.release.run();
        active = bindings.values().toArray(Binding[]::new);
    }

    public static void unbind(String id, Slot slot) {
        var key = new Key(id, slot);
        OWNERS.forget(key);
        remove(key);
    }
    private static void remove(Key key) {
        var old = bindings.remove(key);
        if (old == null) return;
        old.release.run();
        active = bindings.values().toArray(Binding[]::new);
    }
    public static void purge(Predicate<Class<?>> stale) {
        GlbModelLinks.purge(stale);
        rootOwners.purge(stale,roots::remove);
        OWNERS.purge(stale, GlbEquipment::remove);
        replacementsOwner.purge(stale,GlbEquipment::removeRule);
    }
    public static void clear() {
        GlbModelLinks.clear();
        roots.clear();
        rootOwners.clear();
        OWNERS.clear();
        replacementsOwner.clear();
        replacements.clear();
        rules=new Replacement[0];
        for (var b : active) b.release.run();
        bindings.clear();
        active = new Binding[0];
    }

    /** 渲染器内部调用。仅有相关挂载的玩家需要提前渲染 GLB 层。 */
    public static boolean prepare(LivingEntity entity) {
        if ((active.length == 0 && rules.length==0) || !(entity instanceof AbstractClientPlayer) || entity.isInvisible()) return false;
        for(var rule:rules) if(ClientPlayerModels.attached(entity,rule.key.id)) {
            GlbNodes.begin(entity);
            return true;
        }
        for (var b : active) {
            if (ClientPlayerModels.attached(entity, b.key.id)) {
                GlbNodes.begin(entity);
                return true;
            }
        }
        return false;
    }

    /** 渲染器内部调用。节点不可用时保留已完成的原版变换。 */
    public static void apply(LivingEntity entity, Slot slot, PoseStack pose) {
        if (active.length == 0 || !(entity instanceof AbstractClientPlayer) || entity.isInvisible()) return;
        for (var b : active) {
            if (slot != b.key.slot || !ClientPlayerModels.attached(entity, b.key.id)) continue;
            var names=b.node.names();
            for(int i=0;i<names.size();i++) if(GlbNodes.apply(entity,b.key.id,names.get(i),pose)) {
                b.adjust(pose);
                return;
            }
        }
    }
}
