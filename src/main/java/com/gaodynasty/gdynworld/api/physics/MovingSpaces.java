package com.gaodynasty.gdynworld.api.physics;

import com.mojang.logging.LogUtils;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import java.util.UUID;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.resources.ResourceKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** 可选移动空间。只在游戏线程、模组加载完成后查询。位置用格，输入可以是世界坐标或子空间的方块存储坐标。 */
public final class MovingSpaces {
    private MovingSpaces() {}

    /** A temporary binding to a new, independently ticking Sable plot. Server thread only.
     * Base pose is the bottom centre of cell (0,0,0) in world blocks. Close releases the plot
     * to physics without deleting blocks or inventory. No existing world block is assembled. */
    public interface Grid extends Handle {
        Anchor origin();
        boolean follow(Colliders.Pose bottom);
        /** Populate an empty cell of this same plot. Never replaces an occupied cell. */
        boolean put(BlockPos offset, net.minecraft.world.level.block.state.BlockState state);
    }

    /** Call only after authorizing placement. Empty means the optional backend is unavailable. */
    public static java.util.Optional<Grid> newGrid(com.gaodynasty.gdynworld.api.script.ScriptBase owner,
            net.minecraft.server.level.ServerLevel level, Colliders.Pose bottom,
            net.minecraft.world.level.block.state.BlockState first) {
        return com.gaodynasty.gdynworld.internal.physics.SableGrid.create(owner,level,bottom,first);
    }

    // Resolve the optional mod's public API once. No Sable classes in game or script signatures.
    private static final class Backend {
        static final MethodHandle PROJECT=resolve();

        private static MethodHandle resolve() {
            if (!ModList.get().isLoaded("sable")) return null;
            try {
                Object helper=Class.forName("dev.ryanhcode.sable.Sable").getField("HELPER").get(null);
                var type=MethodType.methodType(Vec3.class,Level.class,Vec3.class);
                return MethodHandles.publicLookup().findVirtual(helper.getClass(),"projectOutOfSubLevel",type)
                        .bindTo(helper);
            } catch (ReflectiveOperationException | LinkageError e) {
                LogUtils.getLogger().error("Could not bind Sable coordinate projection",e);
                return null;
            }
        }
    }

    public static boolean available() { return Backend.PROJECT!=null; }

    // Optional linkage stays here. Never resolve the client sublevel class on a server.
    private static final class Frames {
        static final Frames API=bind();
        final MethodHandle containing,id,removed,logical,rotate,transform;
        private Frames() throws ReflectiveOperationException {
            var helper=Class.forName("dev.ryanhcode.sable.Sable").getField("HELPER").get(null);
            var space=Class.forName("dev.ryanhcode.sable.sublevel.SubLevel");
            var pose=Class.forName("dev.ryanhcode.sable.companion.math.Pose3dc");
            var lookup=MethodHandles.publicLookup();
            containing=lookup.findVirtual(helper.getClass(),"getContaining",MethodType.methodType(space,Level.class,Vec3i.class)).bindTo(helper);
            id=lookup.findVirtual(space,"getUniqueId",MethodType.methodType(UUID.class));
            removed=lookup.findVirtual(space,"isRemoved",MethodType.methodType(boolean.class));
            logical=lookup.findVirtual(space,"logicalPose",MethodType.methodType(pose));
            rotate=lookup.findVirtual(pose,"orientation",MethodType.methodType(Quaterniondc.class));
            transform=lookup.findVirtual(pose,"transformPosition",MethodType.methodType(Vec3.class,Vec3.class));
        }
        static Frames bind() {
            if(!available()) return null;
            try { return new Frames(); }
            catch(ReflectiveOperationException | LinkageError ex) {
                LogUtils.getLogger().error("Could not bind Sable frame API",ex);
                return null;
            }
        }
    }

    private static final class RenderFrame {
        static final MethodHandle POSE=resolve();
        private static MethodHandle resolve() {
            try {
                var cls=Class.forName("dev.ryanhcode.sable.sublevel.ClientSubLevel");
                return MethodHandles.publicLookup().unreflect(cls.getMethod("renderPose",float.class));
            } catch(ReflectiveOperationException | LinkageError ex) {
                LogUtils.getLogger().error("Could not bind Sable render pose",ex);
                return null;
            }
        }
    }

    /** Storage block and optional sublevel identity. Scope the anchor to its original dimension. */
    public record Anchor(ResourceKey<Level> dimension,BlockPos block,UUID space) {
        public Anchor { block=block.immutable(); }

        /** For the current dimension's scene snapshot only. */
        public CompoundTag encode() {
            var tag=new CompoundTag();
            tag.putLong("block",block.asLong());
            if(space!=null) tag.putUUID("space",space);
            return tag;
        }

        public static Anchor decode(Level level,CompoundTag tag) {
            return new Anchor(level.dimension(),BlockPos.of(tag.getLong("block")),
                    tag.hasUUID("space")?tag.getUUID("space"):null);
        }

        /** Never force a chunk or replace a missing ship with the ordinary world. */
        public boolean supported(Level level) {
            return dimension.equals(level.dimension()) && level.hasChunkAt(block) && !level.getBlockState(block).isAir();
        }

        /** Test a box aligned to the supporting block's axes, centered at a world position. */
        public boolean canPlace(Level level,Vec3 center,AABB localBox) {
            var pose=new SpatialNode();
            if(!supported(level) || !sample(level,pose,-1) || !Double.isFinite(center.lengthSqr())) return false;
            var storage=Vec3.atCenterOf(block).add(pose.toLocal(center));
            var bounds=localBox.move(storage);
            if(!level.getWorldBorder().isWithinBounds(BlockPos.containing(center))
                    || bounds.minY<level.getMinBuildHeight() || bounds.maxY>level.getMaxBuildHeight()
                    || !level.hasChunksAt(BlockPos.containing(bounds.minX,bounds.minY,bounds.minZ),
                            BlockPos.containing(bounds.maxX,bounds.maxY,bounds.maxZ))) return false;
            if(!level.noCollision(bounds)) return false;
            if(space==null) return true;
            // Test world obstacles as well. The enclosing AABB can conservatively reject a tight fit.
            var box=new AABB(center,center);
            var offset=pose.toLocal(center);
            for(int mask=0;mask<8;mask++) {
                var p=pose.toWorld(offset.add((mask&1)==0?localBox.minX:localBox.maxX,
                        (mask&2)==0?localBox.minY:localBox.maxY,(mask&4)==0?localBox.minZ:localBox.maxZ));
                box=box.minmax(new AABB(p,p));
            }
            return level.noCollision(box);
        }

        /** Write the block-center frame to a root. A missing/replaced plot never becomes a world position. */
        public boolean sample(Level level,SpatialNode root,float partial) {
            if(!dimension.equals(level.dimension())) return false;
            if(root.parent()!=null) throw new IllegalArgumentException("Expected a root node");
            var api=Frames.API;
            try {
                Object current=api==null?null:api.containing.invoke(level,block);
                if(space==null) {
                    if(current!=null || (api==null && ModList.get().isLoaded("sable"))) return false;
                    root.local(Vec3.atCenterOf(block),new Quaterniond());
                    return true;
                }
                if(current==null || (boolean)api.removed.invoke(current) || !space.equals(api.id.invoke(current))) return false;
                Object pose;
                if(level.isClientSide && partial>=0) {
                    if(RenderFrame.POSE==null) return false;
                    pose=RenderFrame.POSE.invoke(current,partial);
                } else pose=api.logical.invoke(current);
                root.local((Vec3)api.transform.invoke(pose,Vec3.atCenterOf(block)),(Quaterniondc)api.rotate.invoke(pose));
                return true;
            } catch(RuntimeException | Error e) { throw e; }
            catch(Throwable e) { throw new IllegalStateException("Sable frame sampling failed",e); }
        }
    }

    /** Capture a storage-space hit. Never pass projected world coordinates for a moving block. */
    public static Anchor anchor(Level level,BlockPos block) {
        var api=Frames.API;
        if(api==null && ModList.get().isLoaded("sable")) throw new IllegalStateException("No Sable frame API");
        try {
            Object current=api==null?null:api.containing.invoke(level,block);
            return new Anchor(level.dimension(),block,current==null?null:java.util.Objects.requireNonNull((UUID)api.id.invoke(current)));
        } catch(RuntimeException | Error e) { throw e; }
        catch(Throwable e) { throw new IllegalStateException("Sable anchor capture failed",e); }
    }

    /** 将子空间中的方块位置或命中点投影到世界。无后端或点已在世界中时返回原值。 */
    public static Vec3 worldPosition(Level level,Vec3 point) {
        var project=Backend.PROJECT;
        if (project==null) return point;
        try {
            return (Vec3)project.invokeExact(level,point);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("Sable coordinate projection failed",e);
        }
    }

    /** 两点分别可以位于不同子空间。 */
    public static double distanceSquared(Level level,Vec3 a,Vec3 b) {
        return worldPosition(level,a).distanceToSqr(worldPosition(level,b));
    }

    /** The face belongs to the block's local axes. The point is always in the world frame. */
    public record BlockTarget(Anchor anchor,net.minecraft.core.Direction face,Vec3 point) {}

    public static BlockTarget pickBlock(Player player,double reach,float partial) {
        if(player.isSpectator() || !(reach>0) || !Double.isFinite(reach)) return null;
        var level=player.level();
        if(!(player.pick(reach,partial,false) instanceof BlockHitResult hit) || hit.getType()!=HitResult.Type.BLOCK) return null;
        var point=worldPosition(level,hit.getLocation());
        if(worldPosition(level,player.getEyePosition(partial)).distanceToSqr(point)>reach*reach+1e-6) return null;
        return new BlockTarget(anchor(level,hit.getBlockPos()),hit.getDirection(),point);
    }
}
