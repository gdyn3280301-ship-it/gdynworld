package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * 分散式自描述上下文收集器：谁定义角色/技能/属性，谁就在原地注册描述文本，
 * 调用 {@link #collect(LivingEntity)} 时自动按实体当前状态聚合，供 AI 提示词与创造窥视镜共用。
 */
public final class AiContext {
    public static final class Collector {
        private final List<String> lines = new ArrayList<>();

        public Collector add(String label, String value) {
            if (value != null && !value.isBlank()) {
                lines.add(label + ": " + value.trim());
            }
            return this;
        }

        public Collector fact(String line) {
            if (line != null && !line.isBlank()) {
                lines.add(line.trim());
            }
            return this;
        }

        public List<String> lines() {
            return Collections.unmodifiableList(lines);
        }

        public String toText() {
            return String.join("\n", lines);
        }
    }

    private static final Map<String, BiConsumer<LivingEntity, Collector>> ENTITY_PROVIDERS = new ConcurrentHashMap<>();
    private static final Map<String, BiConsumer<GdynNpc, Collector>> NPC_PROVIDERS = new ConcurrentHashMap<>();

    private AiContext() {}

    /** 注册通用活体自描述提供器（例如状态效果、战斗属性等）。 */
    public static void describeEntity(String id, BiConsumer<LivingEntity, Collector> provider) {
        ENTITY_PROVIDERS.put(id, provider);
    }

    /** 注册 NPC 专用自描述提供器（例如士气、精力、职业、性格等）。 */
    public static void describeNpc(String id, BiConsumer<GdynNpc, Collector> provider) {
        NPC_PROVIDERS.put(id, provider);
    }

    public static void remove(String id) {
        ENTITY_PROVIDERS.remove(id);
        NPC_PROVIDERS.remove(id);
    }

    /** 为 NPC 写入背景介绍与性格口吻（持久化保存在实体数据中）。 */
    public static void setProfile(LivingEntity entity, String bio, String persona) {
        CompoundTag tag = entity.getPersistentData();
        if (bio != null) tag.putString("lordera_ai_bio", bio);
        if (persona != null) tag.putString("lordera_ai_persona", persona);
    }

    public static String bioOf(LivingEntity entity) {
        return entity.getPersistentData().getString("lordera_ai_bio");
    }

    public static String personaOf(LivingEntity entity) {
        return entity.getPersistentData().getString("lordera_ai_persona");
    }

    /** 聚合目标实体的全部当前事实文本。 */
    public static Collector collect(LivingEntity entity) {
        Collector out = new Collector();
        out.add("Name", entity.getName().getString());
        out.add("Health", String.format("%.1f / %.1f", entity.getHealth(), entity.getMaxHealth()));
        String bio = bioOf(entity);
        if (!bio.isBlank()) out.add("Bio", bio);
        String persona = personaOf(entity);
        if (!persona.isBlank()) out.add("Persona", persona);

        if (entity instanceof GdynNpc npc) {
            var f = npc.faction();
            out.add("Faction", f != null ? Factions.name(f).getString() : "None");
            out.add("Obeying", String.valueOf(npc.obeying()));
        }

        // 挂载脚本的本地化名称与描述
        List<String> scripts = ScriptRuntime.scriptNames(entity);
        if (!scripts.isEmpty()) {
            List<String> descs = new ArrayList<>();
            for (String s : scripts) {
                String shortName = s.contains(":") ? s.substring(s.indexOf(':') + 1) : s;
                if (shortName.contains("/")) shortName = shortName.substring(shortName.lastIndexOf('/') + 1);
                String name = Component.translatableWithFallback("script." + shortName, shortName).getString();
                String descKey = "script." + shortName + ".desc";
                String desc = Component.translatableWithFallback(descKey, "").getString();
                descs.add(desc.isEmpty() ? name : name + " (" + desc + ")");
            }
            out.add("Scripts", String.join("; ", descs));
        }

        // 当前生效状态效果
        if (!entity.getActiveEffects().isEmpty()) {
            List<String> effs = new ArrayList<>();
            for (MobEffectInstance inst : entity.getActiveEffects()) {
                effs.add(inst.getEffect().value().getDisplayName().getString() + " Lv." + (inst.getAmplifier() + 1));
            }
            out.add("Effects", String.join(", ", effs));
        }

        // 扩展模块就地声明的事实
        for (BiConsumer<LivingEntity, Collector> fn : ENTITY_PROVIDERS.values()) {
            try { fn.accept(entity, out); } catch (Throwable ignored) {}
        }
        if (entity instanceof GdynNpc npc) {
            for (BiConsumer<GdynNpc, Collector> fn : NPC_PROVIDERS.values()) {
                try { fn.accept(npc, out); } catch (Throwable ignored) {}
            }
        }
        return out;
    }
}
