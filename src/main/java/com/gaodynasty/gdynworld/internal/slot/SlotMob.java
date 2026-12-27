package com.gaodynasty.gdynworld.internal.slot;

import com.gaodynasty.gdynworld.api.script.Models;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.Level;

/** Holds only slot identity and a serialized binding, never a script class. */
public final class SlotMob extends PathfinderMob {
    private final AdditionalSlots.Kind kind;
    private final int index;
    private CompoundTag last;

    SlotMob(EntityType<? extends SlotMob> type,Level level,AdditionalSlots.Kind kind,int index) {
        super(type,level);
        this.kind=kind;
        this.index=index;
        refreshDimensions();
    }

    public CompoundTag binding() { return AdditionalSlots.data(kind,index); }

    @Override protected Component getTypeName() {
        if(kind==null) return super.getTypeName();
        var row=binding();
        if(!row.getString("name").isEmpty()) return Component.translatable(row.getString("name"));
        return row.isEmpty() ? Component.translatable("entity.gdynworld.script_mob") : Component.literal(row.getString("id"));
    }

    @Override protected EntityDimensions getDefaultDimensions(Pose pose) {
        if(kind!=null) {
            var row=binding();
            if(row.getFloat("w")>0) return EntityDimensions.scalable(row.getFloat("w"),row.getFloat("h"));
        }
        return super.getDefaultDimensions(pose);
    }

    @Override public void tick() {
        CompoundTag row=binding();
        if(last!=row) {
            var old=last;
            last=row;
            refreshDimensions();
            if(!level().isClientSide) {
                String script=row.getString("script");
                if(old!=null && old.contains("model") && !old.getString("modelId").equals(row.getString("modelId")))
                    Models.remove(this,old.getString("modelId"));
                // Persist the exact mount we created. Never unmount a script attached by a different system.
                var saved=getPersistentData();
                String key="gdynworld:slot_mount";
                if(saved.contains(key)) {
                    var previous=saved.getCompound(key);
                    String id=previous.getString("script");
                    if(!id.equals(script)) {
                        var rec=ScriptRuntime.listOf(this).find(id);
                        if(rec!=null && rec.id==previous.getLong("mount")) ScriptRuntime.unmount(this,rec,true,null);
                        saved.remove(key);
                    }
                }
                if(!script.isEmpty() && ScriptRuntime.listOf(this).find(script)==null) {
                    var rec=ScriptRuntime.mount(this,script,null);
                    if(rec!=null) {
                        var owned=new CompoundTag();
                        owned.putString("script",script);
                        owned.putLong("mount",rec.id);
                        saved.put(key,owned);
                    }
                }
                if(row.contains("model")) Models.attach(this,ScriptModel.load(row.getCompound("model")));
            }
        }
        super.tick();
    }
}
