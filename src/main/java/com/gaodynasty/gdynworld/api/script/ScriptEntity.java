package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.*;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots.Kind;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.Vec3;

/** Declare as a static field on a script. The category is part of the saved slot identity. */
public final class ScriptEntity implements AdditionalSlots.Definition {
    private final String id;
    private final CompoundTag row=new CompoundTag();
    private Kind kind=Kind.CREATURE;

    private ScriptEntity(String id) { this.id=AdditionalSlots.requireId(id); }
    public static ScriptEntity define(String id) { return new ScriptEntity(id); }
    public String id() { return id; }
    public Kind kind() { return kind; }
    public ScriptEntity category(MobCategory category) {
        kind=switch(category) {
            case CREATURE -> Kind.CREATURE;
            case MONSTER -> Kind.MONSTER;
            case MISC -> Kind.MISC;
            default -> throw new IllegalArgumentException("Unsupported mob category: "+category);
        };
        return this;
    }
    public ScriptEntity size(float width,float height) {
        if(!(width>0 && width<=64 && height>0 && height<=64)) throw new IllegalArgumentException("Invalid mob dimensions");
        row.putFloat("w",width);
        row.putFloat("h",height);
        return this;
    }
    public ScriptEntity name(String translationKey) { row.putString("name",translationKey); return this; }
    public ScriptEntity script(String scriptId) { row.putString("script",scriptId); return this; }
    public ScriptEntity model(ScriptModel model) {
        row.put("model",model.save());
        row.putString("modelId",model.id());
        return this;
    }
    public CompoundTag encode(MinecraftServer server) { return row.copy(); }
    public EntityType<? extends PathfinderMob> type() {
        int slot=AdditionalSlots.index(kind,id);
        if(slot<0) throw new IllegalStateException("Unbound mob: "+id);
        return EntitySlots.type(kind,slot);
    }
    /** Feet position in blocks. Returns null when creation or join was vetoed. */
    public PathfinderMob spawn(ServerLevel level,Vec3 at) {
        if(!level.getServer().isSameThread()) throw new IllegalStateException("Server thread required");
        var mob=type().create(level);
        if(mob==null) return null;
        mob.moveTo(at.x,at.y,at.z,0,0);
        return level.addFreshEntity(mob) ? mob : null;
    }
    public ItemStack egg() {
        var stack=new ItemStack(Items.PIG_SPAWN_EGG);
        var tag=new CompoundTag();
        tag.putString("id",BuiltInRegistries.ENTITY_TYPE.getKey(type()).toString());
        stack.set(DataComponents.ENTITY_DATA,CustomData.of(tag));
        var name=row.contains("name") ? net.minecraft.network.chat.Component.translatable(row.getString("name"))
                : net.minecraft.network.chat.Component.literal(id);
        stack.set(DataComponents.ITEM_NAME,net.minecraft.network.chat.Component.translatable("item.gdynworld.script_egg",name));
        return stack;
    }
}
