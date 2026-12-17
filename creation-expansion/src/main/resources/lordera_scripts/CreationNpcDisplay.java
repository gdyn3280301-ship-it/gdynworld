package creation;

import com.gaodynasty.gdynworld.api.script.AiContext;
import com.gaodynasty.gdynworld.api.script.Column;
import com.gaodynasty.gdynworld.api.script.ColumnSpec;
import com.gaodynasty.gdynworld.api.script.MoveModes;
import com.gaodynasty.gdynworld.api.script.NpcData;
import com.gaodynasty.gdynworld.api.script.NpcLook;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.api.script.Sounds;
import com.gaodynasty.gdynworld.api.script.ViewData;
import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * 创造附属统一 NPC 配置脚本：外观模型、碰撞箱、阵营、移动方式、AI 角色、6 项音效回调、
 * 装备与实时背包箱子界面、以及自定义死亡掉落箱子界面。
 */
@Script(defaultOn = true)
public final class CreationNpcDisplay extends RuleScript {
    private static final String DISPLAY_ID = "lordera_creation:npc_display";
    private static final String INV_ID = "lordera_creation:npc_inventory";
    private static final String DROPS_NBT_KEY = "lordera_creation_drops";

    private static final Column.Strings SOUND_AMBIENT = NpcData.stringColumn("lordera_creation:sound_ambient", "", ColumnSpec.of().persistent());
    private static final Column.Strings SOUND_HURT = NpcData.stringColumn("lordera_creation:sound_hurt", "", ColumnSpec.of().persistent());
    private static final Column.Strings SOUND_DEATH = NpcData.stringColumn("lordera_creation:sound_death", "", ColumnSpec.of().persistent());
    private static final Column.Strings SOUND_ATTACK = NpcData.stringColumn("lordera_creation:sound_attack", "", ColumnSpec.of().persistent());
    private static final Column.Strings SOUND_STEP = NpcData.stringColumn("lordera_creation:sound_step", "", ColumnSpec.of().persistent());
    private static final Column.Strings SOUND_INTERACT = NpcData.stringColumn("lordera_creation:sound_interact", "", ColumnSpec.of().persistent());

    private static final Map<String, Column.Strings> SOUND_COLUMNS = new LinkedHashMap<>();
    private static final Map<String, EquipmentSlot> SLOTS = new LinkedHashMap<>();
    private static final EquipmentSlot[] EQUIP_ORDER = {
            EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    static {
        SOUND_COLUMNS.put("sound_ambient", SOUND_AMBIENT);
        SOUND_COLUMNS.put("sound_hurt", SOUND_HURT);
        SOUND_COLUMNS.put("sound_death", SOUND_DEATH);
        SOUND_COLUMNS.put("sound_attack", SOUND_ATTACK);
        SOUND_COLUMNS.put("sound_step", SOUND_STEP);
        SOUND_COLUMNS.put("sound_interact", SOUND_INTERACT);

        SLOTS.put("mainhand", EquipmentSlot.MAINHAND);
        SLOTS.put("offhand", EquipmentSlot.OFFHAND);
        SLOTS.put("head", EquipmentSlot.HEAD);
        SLOTS.put("chest", EquipmentSlot.CHEST);
        SLOTS.put("legs", EquipmentSlot.LEGS);
        SLOTS.put("feet", EquipmentSlot.FEET);
    }

    // ViewNet limits each action to 128 characters. Stage one bounded edit per player per view.
    private record Edit(UUID npc, String token, String fields, long started) {}
    private static final Map<ServerPlayer, Edit> pendingDisplay = new WeakHashMap<>();
    private static final Map<ServerPlayer, Edit> savedDisplay = new WeakHashMap<>();
    private static final Map<ServerPlayer, Edit> pendingInv = new WeakHashMap<>();
    private static final Map<ServerPlayer, Edit> savedInv = new WeakHashMap<>();
    private static final Map<GdynNpc, Double> stepDistance = new WeakHashMap<>();
    private final List<Consumer<?>> listeners = new ArrayList<>();

    @Override
    public void onAttach(MinecraftServer server) {
        listen(LivingDamageEvent.Post.class, event -> {
            if (event.getEntity() instanceof GdynNpc victim && !victim.level().isClientSide && event.getNewDamage() > 0f) {
                playSound(victim, SOUND_HURT.get(victim), 1.0f);
            }
            if (event.getSource().getEntity() instanceof GdynNpc attacker && !attacker.level().isClientSide && event.getNewDamage() > 0f) {
                playSound(attacker, SOUND_ATTACK.get(attacker), 1.0f);
            }
        });
        listen(LivingDeathEvent.class, event -> {
            if (event.getEntity() instanceof GdynNpc npc && !npc.level().isClientSide) {
                playSound(npc, SOUND_DEATH.get(npc), 1.0f);
                dropCustomItems(npc);
                stepDistance.remove(npc);
            }
        });
        listen(PlayerInteractEvent.EntityInteract.class, event -> {
            if (event.getHand() == InteractionHand.MAIN_HAND
                    && event.getTarget() instanceof GdynNpc npc
                    && !npc.level().isClientSide) {
                playSound(npc, SOUND_INTERACT.get(npc), 1.0f);
            }
        });
        listen(EntityTickEvent.Post.class, event -> {
            if (!(event.getEntity() instanceof GdynNpc npc) || npc.level().isClientSide || !npc.isAlive()) return;
            String ambient = SOUND_AMBIENT.get(npc);
            if (ambient != null && !ambient.isBlank()
                    && (npc.tickCount + npc.getId() * 13) % 100 == 0
                    && npc.getRandom().nextFloat() < 0.35f) {
                playSound(npc, ambient, 0.9f);
            }
            String step = SOUND_STEP.get(npc);
            if (step != null && !step.isBlank() && npc.onGround()) {
                double dx = npc.getX() - npc.xo;
                double dz = npc.getZ() - npc.zo;
                double move = Math.hypot(dx, dz);
                if (move > 0.02) {
                    double acc = stepDistance.getOrDefault(npc, 0.0) + move;
                    if (acc >= 1.8) {
                        acc -= 1.8;
                        playSound(npc, step, 0.45f);
                    }
                    stepDistance.put(npc, acc);
                }
            }
        });
    }

    @Override
    public void onDetach(MinecraftServer server) {
        for (Consumer<?> l : listeners) {
            NeoForge.EVENT_BUS.unregister(l);
        }
        listeners.clear();
        stepDistance.clear();
    }

    private <T extends net.neoforged.bus.api.Event> void listen(Class<T> type, Consumer<T> handler) {
        NeoForge.EVENT_BUS.addListener(type, handler);
        listeners.add(handler);
    }

    private static void playSound(GdynNpc npc, String soundId, float volume) {
        if (soundId == null || soundId.isBlank()) return;
        float pitch = 0.92f + npc.getRandom().nextFloat() * 0.16f;
        try {
            Sounds.on(npc, soundId.trim(), SoundSource.NEUTRAL, volume, pitch);
        } catch (Exception ignored) {
        }
    }

    private static void dropCustomItems(GdynNpc npc) {
        for (ItemStack stack : readDrops(npc)) {
            if (!stack.isEmpty()) {
                Containers.dropItemStack(npc.level(), npc.getX(), npc.getY(), npc.getZ(), stack.copy());
            }
        }
    }

    @Override
    public void view(String id, ServerPlayer player, ViewTarget target, ViewData out) {
        if (DISPLAY_ID.equals(id)) {
            viewDisplay(player, target, out);
        } else if (INV_ID.equals(id)) {
            viewInventory(player, target, out);
        }
    }

    @Override
    public void viewAction(String id, ServerPlayer player, ViewTarget target, String action) {
        if (DISPLAY_ID.equals(id)) {
            actionDisplay(player, target, action);
        } else if (INV_ID.equals(id)) {
            actionInventory(player, target, action);
        }
    }

    // ==================== 外观 / 阵营 / 音效 / AI ====================

    private void viewDisplay(ServerPlayer player, ViewTarget target, ViewData out) {
        GdynNpc npc = target.npc(player.serverLevel());
        if (npc == null || !npc.isAlive()) return;
        out.put("npc", npc.getUUID().toString());
        boolean op = player.hasPermissions(2);
        if (!op && !NpcCommands.canCommand(player, npc)) {
            out.put("denied", true);
            return;
        }
        EntityDimensions dims = npc.getDefaultDimensions(Pose.STANDING);
        out.put("readonly", !op)
                .put("hp", npc.getHealth())
                .put("effective_max", npc.getMaxHealth())
                .put("model", NpcLook.model(npc))
                .put("width", dims.width())
                .put("height", dims.height())
                .put("faction", readFaction(npc))
                .put("move_mode", readMoveMode(npc))
                .put("ai_bio", AiContext.bioOf(npc))
                .put("ai_persona", AiContext.personaOf(npc));
        SOUND_COLUMNS.forEach((key, col) -> {
            String v = col.get(npc);
            out.put(key, v == null ? "" : v);
        });
        Edit ack = savedDisplay.get(player);
        if (op && ack != null && ack.npc().equals(npc.getUUID())) out.put("saved", ack.token());
    }

    private void actionDisplay(ServerPlayer player, ViewTarget target, String action) {
        if (!player.hasPermissions(2) || action.length() > 128) return;
        GdynNpc npc = target.npc(player.serverLevel());
        if (npc == null || !npc.isAlive()) return;
        String[] parts = action.split(":", 3);
        if (parts.length != 3 || !parts[1].matches("[0-9a-f]{16}")) return;
        String token = parts[1], data = parts[2];
        long now = player.serverLevel().getGameTime();
        UUID uuid = npc.getUUID();
        if (parts[0].equals("begin_display")) {
            if (data.startsWith(uuid + "/")) pendingDisplay.put(player, new Edit(uuid, token, data.substring(37), now));
            return;
        }
        Edit edit = pendingDisplay.remove(player);
        if (edit == null || !edit.npc().equals(uuid) || !edit.token().equals(token)
                || now - edit.started() > 200 || edit.fields().length() + data.length() > 2048) return;
        String fields = edit.fields() + data;
        if (parts[0].equals("more_display")) {
            pendingDisplay.put(player, new Edit(uuid, token, fields, edit.started()));
            return;
        }
        if (!parts[0].equals("apply_display") || !applyDisplay(npc, fields)) return;
        savedDisplay.put(player, new Edit(uuid, token, "", now));
    }

    private static String readFaction(GdynNpc npc) {
        if (!npc.hasFactionOverride()) return "follow";
        DyeColor color = npc.factionOverrideValue();
        return color == null ? "none" : color.getName();
    }

    private static String readMoveMode(GdynNpc npc) {
        String modeId = MoveModes.of(npc).id();
        if (MoveModes.FLY.equals(modeId)) return "fly";
        if ("lordera:swim".equals(modeId) || "swim".equals(modeId)) return "swim";
        return "walk";
    }

    private static boolean applyDisplay(GdynNpc npc, String fields) {
        String model = null;
        Float width = null;
        Float height = null;
        String faction = null;
        DyeColor factionColor = null;
        String moveMode = null;
        String bio = null;
        String persona = null;
        Map<String, String> soundUpdates = new LinkedHashMap<>();

        for (String field : fields.split("\\n")) {
            int split = field.indexOf('=');
            if (split < 1) return false;
            String key = field.substring(0, split);
            String raw = field.substring(split + 1);
            if (SOUND_COLUMNS.containsKey(key)) {
                soundUpdates.put(key, clampText(raw.trim(), 128));
                continue;
            }
            switch (key) {
                case "model" -> model = clampText(raw.trim(), 128);
                case "width" -> {
                    Float parsed = parseDimension(raw);
                    if (parsed == null) return false;
                    width = parsed;
                }
                case "height" -> {
                    Float parsed = parseDimension(raw);
                    if (parsed == null) return false;
                    height = parsed;
                }
                case "faction" -> {
                    String normalized = raw.trim().toLowerCase(Locale.ROOT);
                    if (normalized.equals("follow") || normalized.equals("none")) {
                        faction = normalized;
                        factionColor = null;
                    } else {
                        DyeColor color = DyeColor.byName(normalized, null);
                        if (color == null) return false;
                        faction = normalized;
                        factionColor = color;
                    }
                }
                case "move_mode" -> {
                    String normalized = raw.trim().toLowerCase(Locale.ROOT);
                    if (!normalized.equals("walk") && !normalized.equals("fly") && !normalized.equals("swim")) {
                        return false;
                    }
                    moveMode = normalized;
                }
                case "ai_bio" -> bio = clampText(raw, 256);
                case "ai_persona" -> persona = clampText(raw, 256);
                default -> { return false; }
            }
        }

        if (model != null) {
            NpcLook.model(npc, model.isBlank() ? "" : model);
        }
        if (width != null || height != null) {
            EntityDimensions cur = npc.getDefaultDimensions(Pose.STANDING);
            float w = width != null ? width : cur.width();
            float h = height != null ? height : cur.height();
            if ((width != null && w <= 0f) || (height != null && h <= 0f)) {
                NpcLook.size(npc, 0f, 0f);
            } else {
                NpcLook.size(npc, Math.clamp(w, 0.1f, 16f), Math.clamp(h, 0.1f, 16f));
            }
        }
        if (faction != null) {
            switch (faction) {
                case "follow" -> npc.setFactionOverride(false, null);
                case "none" -> npc.setFactionOverride(true, null);
                default -> npc.setFactionOverride(true, factionColor);
            }
        }
        if (moveMode != null) {
            switch (moveMode) {
                case "walk" -> MoveModes.set(npc, MoveModes.GROUND);
                case "fly" -> MoveModes.set(npc, MoveModes.FLY);
                case "swim" -> {
                    if (!MoveModes.set(npc, "lordera:swim") && !MoveModes.set(npc, "swim")) {
                        MoveModes.set(npc, MoveModes.GROUND);
                    }
                }
            }
        }
        if (bio != null || persona != null) {
            AiContext.setProfile(npc, bio, persona);
        }
        soundUpdates.forEach((key, val) -> {
            Column.Strings col = SOUND_COLUMNS.get(key);
            if (col != null) col.set(npc, val);
        });
        return true;
    }

    // ==================== 装备 / 实时背包箱子 / 自定义掉落箱子 ====================

    private void viewInventory(ServerPlayer player, ViewTarget target, ViewData out) {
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
                .put("hp", npc.getHealth())
                .put("effective_max", npc.getMaxHealth());

        for (var e : SLOTS.entrySet()) {
            ItemStack s = npc.getItemBySlot(e.getValue());
            out.put(e.getKey(), s.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(s.getItem()).toString());
        }

        // 实时背包摘要
        StringBuilder bag = new StringBuilder();
        var inv = npc.backpack();
        int nonEmpty = 0;
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (!s.isEmpty()) {
                if (nonEmpty > 0) bag.append(", ");
                bag.append(s.getHoverName().getString()).append(" x").append(s.getCount());
                nonEmpty++;
                if (nonEmpty >= 8) break;
            }
        }
        out.put("bag_summary", nonEmpty == 0 ? "" : bag.toString());

        // 自定义死亡掉落物摘要
        StringBuilder drops = new StringBuilder();
        int dropCount = 0;
        for (ItemStack s : readDrops(npc)) {
            if (!s.isEmpty()) {
                if (dropCount > 0) drops.append(", ");
                drops.append(s.getHoverName().getString()).append(" x").append(s.getCount());
                dropCount++;
                if (dropCount >= 8) break;
            }
        }
        out.put("drops_summary", dropCount == 0 ? "" : drops.toString());

        Edit ack = savedInv.get(player);
        if (op && ack != null && ack.npc().equals(npc.getUUID())) out.put("saved", ack.token());
    }

    private void actionInventory(ServerPlayer player, ViewTarget target, String action) {
        if (!player.hasPermissions(2) || action.length() > 128) return;
        GdynNpc npc = target.npc(player.serverLevel());
        if (npc == null || !npc.isAlive()) return;
        String[] parts = action.split(":", 3);
        if (parts.length != 3 || !parts[1].matches("[0-9a-f]{16}")) return;
        String token = parts[1], data = parts[2];
        long now = player.serverLevel().getGameTime();
        UUID uuid = npc.getUUID();

        if (parts[0].equals("quick_inv")) {
            if (!data.startsWith(uuid + "/")) return;
            switch (data.substring(37)) {
                case "open_inventory" -> openUnifiedInventoryMenu(player, npc);
                case "open_backpack" -> openBackpackMenu(player, npc);
                case "open_drops" -> openDropsMenu(player, npc);
                case "copy_mainhand" -> npc.setItemSlot(EquipmentSlot.MAINHAND, player.getMainHandItem().copy());
                case "copy_armor" -> {
                    for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                        npc.setItemSlot(slot, player.getItemBySlot(slot).copy());
                    }
                }
                case "copy_all" -> {
                    for (EquipmentSlot slot : EquipmentSlot.values()) {
                        npc.setItemSlot(slot, player.getItemBySlot(slot).copy());
                    }
                }
                case "clear_equip" -> {
                    for (EquipmentSlot slot : EquipmentSlot.values()) {
                        npc.setItemSlot(slot, ItemStack.EMPTY);
                    }
                }
                default -> { return; }
            }
        } else if (parts[0].equals("begin_inv")) {
            if (data.startsWith(uuid + "/")) pendingInv.put(player, new Edit(uuid, token, data.substring(37), now));
            return;
        } else {
            Edit edit = pendingInv.remove(player);
            if (edit == null || !edit.npc().equals(uuid) || !edit.token().equals(token)
                    || now - edit.started() > 200 || edit.fields().length() + data.length() > 1024) return;
            String fields = edit.fields() + data;
            if (parts[0].equals("more_inv")) {
                pendingInv.put(player, new Edit(uuid, token, fields, edit.started()));
                return;
            }
            if (!parts[0].equals("apply_inv") || !applyInv(npc, fields)) return;
        }
        savedInv.put(player, new Edit(uuid, token, "", now));
    }

    /** 打开 CNPC 风格一体化装备/背包/死亡掉落原生容器界面（经由附属模组注册的 NpcInventoryMenu）。 */
    private static void openUnifiedInventoryMenu(ServerPlayer player, GdynNpc npc) {
        try {
            Class<?> menuClass = Class.forName("com.gaodynasty.lordera.creation.inventory.NpcInventoryMenu");
            menuClass.getMethod("open", ServerPlayer.class, GdynNpc.class).invoke(null, player, npc);
            return;
        } catch (ReflectiveOperationException ignored) {
        }
        openBackpackMenu(player, npc);
    }

    /** 打开原生 6 行箱子界面：第 1 行(0-5)直连 NPC 6 槽装备，第 2-6 行(9-53)直连 NPC 真实背包。 */
    private static void openBackpackMenu(ServerPlayer player, GdynNpc npc) {
        Container container = new NpcBackpackContainer(npc);
        Component title = Component.translatable("gui.lordera_creation.inv.chest_backpack", npc.getDisplayName());
        player.openMenu(new SimpleMenuProvider((syncId, inv, p) -> ChestMenu.sixRows(syncId, inv, container), title));
    }

    /** 打开原生 3 行箱子界面：直接拖放配置 NPC 自定义死亡掉落物。 */
    private static void openDropsMenu(ServerPlayer player, GdynNpc npc) {
        SimpleContainer container = new SimpleContainer(27) {
            @Override
            public void setChanged() {
                super.setChanged();
                saveDrops(npc, this);
            }

            @Override
            public void stopOpen(Player p) {
                super.stopOpen(p);
                saveDrops(npc, this);
            }

            @Override
            public boolean stillValid(Player p) {
                return npc.isAlive() && p.distanceToSqr(npc) <= 64 * 64;
            }
        };
        List<ItemStack> saved = readDrops(npc);
        for (int i = 0; i < Math.min(27, saved.size()); i++) {
            container.setItem(i, saved.get(i));
        }
        Component title = Component.translatable("gui.lordera_creation.inv.chest_drops", npc.getDisplayName());
        player.openMenu(new SimpleMenuProvider((syncId, inv, p) -> ChestMenu.threeRows(syncId, inv, container), title));
    }

    private static List<ItemStack> readDrops(GdynNpc npc) {
        List<ItemStack> result = new ArrayList<>(27);
        for (int i = 0; i < 27; i++) result.add(ItemStack.EMPTY);
        CompoundTag root = npc.getPersistentData();
        if (!root.contains(DROPS_NBT_KEY, Tag.TAG_LIST)) return result;
        ListTag list = root.getList(DROPS_NBT_KEY, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            int slot = entry.getByte("Slot") & 0xFF;
            if (slot < 27) {
                ItemStack stack = ItemStack.parseOptional(npc.registryAccess(), entry.getCompound("Item"));
                if (!stack.isEmpty()) result.set(slot, stack);
            }
        }
        return result;
    }

    private static void saveDrops(GdynNpc npc, Container container) {
        ListTag list = new ListTag();
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (!stack.isEmpty()) {
                CompoundTag entry = new CompoundTag();
                entry.putByte("Slot", (byte) i);
                entry.put("Item", stack.saveOptional(npc.registryAccess()));
                list.add(entry);
            }
        }
        npc.getPersistentData().put(DROPS_NBT_KEY, list);
    }

    /** 实时双向绑定 NPC 6 槽装备 + NPC 真实背包的 54 格原版容器。 */
    private static final class NpcBackpackContainer implements Container {
        private final GdynNpc npc;

        NpcBackpackContainer(GdynNpc npc) {
            this.npc = npc;
        }

        @Override
        public int getContainerSize() {
            return 54;
        }

        @Override
        public boolean isEmpty() {
            for (EquipmentSlot s : EQUIP_ORDER) {
                if (!npc.getItemBySlot(s).isEmpty()) return false;
            }
            var bp = npc.backpack();
            for (int i = 0; i < bp.getSlots(); i++) {
                if (!bp.getStackInSlot(i).isEmpty()) return false;
            }
            return true;
        }

        @Override
        public ItemStack getItem(int slot) {
            if (slot >= 0 && slot < EQUIP_ORDER.length) {
                return npc.getItemBySlot(EQUIP_ORDER[slot]);
            }
            int bpIdx = slot - 9;
            var bp = npc.backpack();
            if (bpIdx >= 0 && bpIdx < bp.getSlots()) {
                return bp.getStackInSlot(bpIdx);
            }
            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            if (amount <= 0) return ItemStack.EMPTY;
            ItemStack cur = getItem(slot);
            if (cur.isEmpty()) return ItemStack.EMPTY;
            ItemStack split = cur.split(amount);
            setItem(slot, cur.isEmpty() ? ItemStack.EMPTY : cur);
            return split;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            ItemStack cur = getItem(slot);
            if (cur.isEmpty()) return ItemStack.EMPTY;
            setItem(slot, ItemStack.EMPTY);
            return cur;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (slot >= 0 && slot < EQUIP_ORDER.length) {
                npc.setItemSlot(EQUIP_ORDER[slot], stack);
                return;
            }
            int bpIdx = slot - 9;
            var bp = npc.backpack();
            if (bpIdx >= 0 && bpIdx < bp.getSlots()) {
                bp.setStackInSlot(bpIdx, stack);
            }
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            if (slot >= 0 && slot < EQUIP_ORDER.length) return true;
            int bpIdx = slot - 9;
            return bpIdx >= 0 && bpIdx < npc.backpack().getSlots();
        }

        @Override
        public void setChanged() {
        }

        @Override
        public boolean stillValid(Player player) {
            return npc.isAlive() && player.distanceToSqr(npc) <= 64 * 64;
        }

        @Override
        public void clearContent() {
            for (EquipmentSlot s : EQUIP_ORDER) npc.setItemSlot(s, ItemStack.EMPTY);
            var bp = npc.backpack();
            for (int i = 0; i < bp.getSlots(); i++) bp.setStackInSlot(i, ItemStack.EMPTY);
        }
    }

    private static boolean applyInv(GdynNpc npc, String fields) {
        for (String line : fields.split("\\n")) {
            int eq = line.indexOf('=');
            if (eq < 1) return false;
            String key = line.substring(0, eq);
            String raw = line.substring(eq + 1).trim();
            EquipmentSlot slot = SLOTS.get(key);
            if (slot != null) {
                if (raw.isEmpty()) {
                    npc.setItemSlot(slot, ItemStack.EMPTY);
                } else {
                    ItemStack stack = resolveItem(raw);
                    if (stack.isEmpty()) return false;
                    npc.setItemSlot(slot, stack);
                }
            }
        }
        return true;
    }

    private static ItemStack resolveItem(String id) {
        ItemStack scriptStack = ScriptItem.stackOf(id, 1);
        if (!scriptStack.isEmpty()) return scriptStack;
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.get(rl);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    private static Float parseDimension(String raw) {
        try {
            double v = Double.parseDouble(raw);
            if (!Double.isFinite(v) || v < 0 || v > 16) return null;
            return (float) v;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static String clampText(String raw, int maxCodePoints) {
        return raw.substring(0, raw.offsetByCodePoints(0, Math.min(maxCodePoints, raw.codePointCount(0, raw.length()))));
    }
}
