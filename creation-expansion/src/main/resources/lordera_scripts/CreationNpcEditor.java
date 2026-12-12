package creation;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ViewData;
import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

@Script(defaultOn = true)
public final class CreationNpcEditor extends RuleScript {
    private static final String ID = "lordera_creation:npc_editor";
    private record Stat(String key, Holder<Attribute> attribute, double min, double max) {}
    private static final List<Stat> STATS = List.of(
            new Stat("scale", Attributes.SCALE, .3, 4),
            new Stat("max_hp", Attributes.MAX_HEALTH, 1, 100000),
            new Stat("attack", Attributes.ATTACK_DAMAGE, 0, 1000),
            new Stat("armor", Attributes.ARMOR, 0, 100),
            new Stat("toughness", Attributes.ARMOR_TOUGHNESS, 0, 100),
            new Stat("speed", Attributes.MOVEMENT_SPEED, .05, 1.5),
            new Stat("follow_range", Attributes.FOLLOW_RANGE, 4, 128),
            new Stat("knockback_res", Attributes.KNOCKBACK_RESISTANCE, 0, 1));

    // ViewNet limits each action to 128 characters. Stage one bounded edit per player.
    private record Edit(UUID npc, String token, String fields, long started) {}
    private static final Map<ServerPlayer, Edit> pending = new WeakHashMap<>();
    private static final Map<ServerPlayer, Edit> saved = new WeakHashMap<>();

    @Override
    public void view(String id, ServerPlayer player, ViewTarget target, ViewData out) {
        if (!ID.equals(id)) return;
        GdynNpc npc = target.npc(player.serverLevel());
        if (npc == null || !npc.isAlive()) return;
        out.put("npc", npc.getUUID().toString());
        boolean op = player.hasPermissions(2);
        if (!op && !NpcCommands.canCommand(player, npc)) {
            out.put("denied", true);
            return;
        }
        out.put("readonly", !op)
                .put("name", npc.hasCustomName() ? npc.getCustomName().getString() : "")
                .put("name_visible", npc.isCustomNameVisible()).put("glowing", npc.hasGlowingTag())
                .put("silent", npc.isSilent()).put("no_gravity", npc.isNoGravity())
                .put("no_ai", npc.isNoAi()).put("invulnerable", npc.isInvulnerable())
                .put("hp", npc.getHealth()).put("effective_max", npc.getMaxHealth())
                .put("owner_key", npc.ownerKey()).put("pos_x", npc.getX())
                .put("pos_y", npc.getY()).put("pos_z", npc.getZ());
        for (Stat stat : STATS) out.put(stat.key(), npc.getAttributeBaseValue(stat.attribute()));
        Edit ack = saved.get(player);
        if (op && ack != null && ack.npc().equals(npc.getUUID())) out.put("saved", ack.token());
    }

    @Override
    public void viewAction(String id, ServerPlayer player, ViewTarget target, String action) {
        if (!ID.equals(id) || !player.hasPermissions(2) || action.length() > 128) return;
        GdynNpc npc = target.npc(player.serverLevel());
        if (npc == null || !npc.isAlive()) return;
        String[] parts = action.split(":", 3);
        if (parts.length != 3 || !parts[1].matches("[0-9a-f]{16}")) return;
        String token = parts[1], data = parts[2];
        long now = player.serverLevel().getGameTime();
        UUID uuid = npc.getUUID();
        if (parts[0].equals("quick_action")) {
            if (!data.startsWith(uuid + "/")) return;
            switch (data.substring(37)) {
                case "heal_full" -> npc.setHealth(npc.getMaxHealth());
                case "clear_target" -> {
                    npc.setTarget(null);
                    npc.setLastHurtByMob(null);
                }
                case "claim_owner" -> npc.setOwner(player.getUUID());
                default -> { return; }
            }
        } else if (parts[0].equals("begin_stats")) {
            if (data.startsWith(uuid + "/")) pending.put(player, new Edit(uuid, token, data.substring(37), now));
            return;
        } else {
            Edit edit = pending.remove(player);
            if (edit == null || !edit.npc().equals(uuid) || !edit.token().equals(token)
                    || now - edit.started() > 200 || edit.fields().length() + data.length() > 768) return;
            String fields = edit.fields() + data;
            if (parts[0].equals("more_stats")) {
                pending.put(player, new Edit(uuid, token, fields, edit.started()));
                return;
            }
            if (!parts[0].equals("apply_stats") || !apply(npc, fields)) return;
        }
        saved.put(player, new Edit(uuid, token, "", now));
    }

    // Validate every field before mutation. Absent fields retain live values, including combat damage.
    private static boolean apply(GdynNpc npc, String fields) {
        Map<String, Double> values = new HashMap<>();
        String name = null;
        for (String field : fields.split("\\n")) {
            int split = field.indexOf('=');
            if (split < 1) return false;
            String key = field.substring(0, split), raw = field.substring(split + 1);
            if (key.equals("name")) {
                name = raw.substring(0, raw.offsetByCodePoints(0, Math.min(64, raw.codePointCount(0, raw.length()))));
                continue;
            }
            try {
                double value = Double.parseDouble(raw);
                if (!Double.isFinite(value)) return false;
                values.put(key, value);
            } catch (NumberFormatException invalid) {
                return false;
            }
        }
        for (Stat stat : STATS) {
            Double value = values.get(stat.key());
            if (value != null) npc.getAttribute(stat.attribute()).setBaseValue(Math.clamp(value, stat.min(), stat.max()));
        }
        if (values.containsKey("hp") || values.containsKey("max_hp")) {
            double hp = values.getOrDefault("hp", (double) npc.getHealth());
            npc.setHealth((float) Math.clamp(hp, 1, Math.max(1, Math.min(npc.getMaxHealth(),
                    npc.getAttributeBaseValue(Attributes.MAX_HEALTH)))));
        }
        if (name != null) npc.setCustomName(name.isBlank() ? null : Component.literal(name));
        values.forEach((key, value) -> {
            boolean enabled = value != 0;
            switch (key) {
                case "name_visible" -> npc.setCustomNameVisible(enabled);
                case "glowing" -> npc.setGlowingTag(enabled);
                case "silent" -> npc.setSilent(enabled);
                case "no_gravity" -> npc.setNoGravity(enabled);
                case "no_ai" -> npc.setNoAi(enabled);
                case "invulnerable" -> npc.setInvulnerable(enabled);
            }
        });
        return true;
    }
}
