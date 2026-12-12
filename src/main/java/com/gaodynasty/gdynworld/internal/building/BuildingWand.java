package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.registry.GdynDataComponents;
import com.gaodynasty.gdynworld.internal.registry.GdynItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * 建筑法杖的服务端逻辑，仅管理员可使用。客户端将鼠标、键盘输入封装为 {@link WandActionPayload}，见 {@code BuildingWandInput}。
 * 这里把每个操作应用到法杖的 {@link WandState} 或游戏世界。
 * <p>
 * 模式：SELECT (角落，扩展，保存), PLACE (选择，旋转，raise/lower,地点), EDIT (选择建筑物，然后更新其 蓝图从世界，注册或拆除它).
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class BuildingWand {
    /** 可保存的选区在各坐标轴上的最大长度。 */
    public static final int MAX_SIZE = 96;

    private BuildingWand() {}

    public static WandState state(ItemStack stack) {
        return stack.getOrDefault(GdynDataComponents.WAND.get(), WandState.EMPTY);
    }

    private static boolean allowed(Player player) {
        if (player.hasPermissions(2)) {
            return true;
        }
        player.displayClientMessage(Component.translatable("message.gdynworld.wand.no_permission"), true);
        return false;
    }

    @Nullable
    private static ItemStack heldWand(Player player) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.is(GdynItems.BUILDING_WAND.get())) {
                return stack;
            }
        }
        return null;
    }

    /** 棒子永远不会打破块 (其左键是棒子操作，处理客户端). */
    @SubscribeEvent
    static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getItemStack().is(GdynItems.BUILDING_WAND.get())) {
            event.setCanceled(true);
        }
    }

    public static void handleAction(WandActionPayload p, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || !allowed(player)) {
            return;
        }
        ItemStack stack = heldWand(player);
        if (stack == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        BuildingTypes types = BuildingTypes.get(player.server);
        BuildingManager buildings = BuildingManager.get(level);
        WandState s = state(stack);
        WandState next = s;
        switch (p.action()) {
            case SET_MODE -> next = s.withMode(WandState.Mode.values()[Math.floorMod(p.value(), WandState.Mode.values().length)]);
            case SET_POS1 -> {
                next = s.withPos1(p.pos());
                tell(player, "pos1", format(p.pos()));
            }
            case SET_POS2 -> {
                next = s.withPos2(p.pos());
                tell(player, "pos2", format(p.pos()));
            }
            case CLEAR_SELECTION -> next = s.clearSelection();
            case EXPAND -> next = expand(s, Direction.from3DDataValue(p.value()), "-".equals(p.text()) ? -1 : 1);
            case SAVE -> save(player, s, p.text(), BuildingCategory.byId(p.value()));
            case SELECT_TYPE -> next = s.withBuilding(p.text().isEmpty() ? Optional.empty()
                    : Optional.ofNullable(ResourceLocation.tryParse(p.text())));
            case PLACE -> place(player, s, p.pos().above(s.offsetY()));
            case ROTATE -> next = s.rotated(p.value());
            case OFFSET_Y -> next = s.offset(p.value());
            case SET_REGISTER -> next = s.withRegister(p.value() != 0);
            case PICK_AT -> next = pickAt(player, s, buildings.at(p.pos()));
            case CLEAR_TARGET -> next = s.withTarget(Optional.empty());
            case UPDATE_BLUEPRINT, UNREGISTER, DEMOLISH -> next = editTarget(player, s, p.action(), level, types, buildings);
            case RENAME_TYPE -> {
                BuildingType t = typeOf(types, p.text());
                String name = p.text2().trim();
                if (t != null && !name.isEmpty()) {
                    types.put(new BuildingType(t.id(), name, t.structure(), t.category(), t.size(), t.housing(), t.storage(), t.claimRadius()));
                    BuildingSync.sendTypes(player.server);
                }
            }
            case SET_CATEGORY -> {
                BuildingType t = typeOf(types, p.text());
                if (t != null) {
                    types.put(new BuildingType(t.id(), t.name(), t.structure(), BuildingCategory.byId(p.value()), t.size(), t.housing(), t.storage(), t.claimRadius()));
                    BuildingSync.sendTypes(player.server);
                }
            }
            case DELETE_TYPE -> {
                BuildingType t = typeOf(types, p.text());
                if (t != null) {
                    types.remove(t.id());
                    for (ServerLevel l : player.server.getAllLevels()) {
                        BuildingManager.get(l).removeType(t.id());
                    }
                    if (s.building().map(t.id()::equals).orElse(false)) {
                        next = s.withBuilding(Optional.empty());
                    }
                    BuildingSync.sendTypes(player.server);
                    tell(player, "deleted_type", t.name());
                }
            }
        }
        if (!next.equals(s)) {
            stack.set(GdynDataComponents.WAND.get(), next);
        }
    }

    @Nullable
    private static BuildingType typeOf(BuildingTypes types, String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null ? types.get(rl) : null;
    }

    /** 增加 (或缩小) 选项在给定的侧面的一个方块。 */
    private static WandState expand(WandState s, Direction side, int amount) {
        if (s.pos1().isEmpty() || s.pos2().isEmpty()) {
            return s;
        }
        BlockPos a = s.pos1().get(), b = s.pos2().get();
        BlockPos min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
        BlockPos max = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
        BlockPos step = new BlockPos(side.getNormal().multiply(amount));
        if (side.getAxisDirection() == Direction.AxisDirection.POSITIVE) {
            max = max.offset(step);
        } else {
            min = min.offset(step);
        }
        if (max.getX() < min.getX() || max.getY() < min.getY() || max.getZ() < min.getZ()) {
            return s; // 不能缩小到一个方块以下
        }
        return s.withSelection(min, max);
    }

    private static WandState pickAt(ServerPlayer player, WandState s, @Nullable BuildingInstance b) {
        if (b == null) {
            tell(player, "no_building_here");
            return s;
        }
        BoundingBox box = b.bounds();
        return switch (s.mode()) {
            case SELECT -> s.withSelection(new BlockPos(box.minX(), box.minY(), box.minZ()), new BlockPos(box.maxX(), box.maxY(), box.maxZ()));
            case PLACE -> s.withBuilding(Optional.of(b.typeId())).rotated(b.rotation().ordinal() - s.rotation());
            case EDIT -> s.withTarget(Optional.of(b.id()));
        };
    }

    private static WandState editTarget(ServerPlayer player, WandState s, WandActionPayload.Action action, ServerLevel level,
                                        BuildingTypes types, BuildingManager buildings) {
        BuildingInstance b = s.target().map(buildings::get).orElse(null);
        if (b == null) {
            tell(player, "no_target");
            return s.withTarget(Optional.empty());
        }
        BuildingType type = types.get(b.typeId());
        StructureTemplate template = type != null ? Blueprints.get(level, type.structure()) : null;
        switch (action) {
            case UPDATE_BLUEPRINT -> {
                if (type == null) {
                    return s;
                }
                // 捕获是轴的，所以
                // 记录在盒子角重新锁定，没有旋转。
                BoundingBox box = b.bounds();
                BlockPos min = new BlockPos(box.minX(), box.minY(), box.minZ());
                Vec3i size = new Vec3i(box.getXSpan(), box.getYSpan(), box.getZSpan());
                Blueprints.save(level, type.structure(), min, size, player.getGameProfile().getName());
                types.put(type.withSize(size));
                buildings.remove(b.id());
                buildings.add(new BuildingInstance(b.id(), b.typeId(), min, Rotation.NONE, b.owner(), box, 1.0F));
                BuildingSync.sendTypes(player.server);
                tell(player, "updated", type.name());
                return s;
            }
            case UNREGISTER -> {
                buildings.remove(b.id());
                tell(player, "unregistered");
                return s.withTarget(Optional.empty());
            }
            case DEMOLISH -> {
                if (template != null) {
                    Blueprints.demolish(level, template, b.origin(), b.rotation());
                }
                buildings.remove(b.id());
                tell(player, "demolished");
                return s.withTarget(Optional.empty());
            }
            default -> {
                return s;
            }
        }
    }

    private static void place(ServerPlayer player, WandState s, BlockPos origin) {
        if (s.building().isEmpty()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        BuildingType type = BuildingTypes.get(level.getServer()).get(s.building().get());
        StructureTemplate template = type != null ? Blueprints.get(level, type.structure()) : null;
        if (template == null) {
            tell(player, "missing");
            return;
        }
        Blueprints.place(level, template, origin, s.rotationValue());
        if (s.register()) {
            BoundingBox bounds = Blueprints.bounds(template, origin, s.rotationValue());
            float completeness = Math.max(0.0F, Blueprints.completeness(level, template, origin, s.rotationValue()));
            BuildingManager.get(level).add(new BuildingInstance(UUID.randomUUID(), type.id(), origin, s.rotationValue(),
                    type.category() == BuildingCategory.NATURAL ? null : player.getUUID(), bounds, completeness));
        }
        tell(player, s.register() ? "placed_building" : "pasted", type.name());
    }

    private static void save(ServerPlayer player, WandState s, String name, BuildingCategory category) {
        String trimmed = name.trim();
        if (s.pos1().isEmpty() || s.pos2().isEmpty() || trimmed.isEmpty()) {
            tell(player, "need_selection");
            return;
        }
        BlockPos a = s.pos1().get(), b = s.pos2().get();
        BlockPos min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
        Vec3i size = new Vec3i(Math.abs(a.getX() - b.getX()) + 1, Math.abs(a.getY() - b.getY()) + 1, Math.abs(a.getZ() - b.getZ()) + 1);
        if (size.getX() > MAX_SIZE || size.getY() > MAX_SIZE || size.getZ() > MAX_SIZE) {
            tell(player, "too_big", MAX_SIZE);
            return;
        }
        BuildingTypes types = BuildingTypes.get(player.server);
        ResourceLocation id = uniqueId(types, trimmed);   // 外置蓝图：gdynworld/blueprints/buildings/<名字>.nbt，所有存档通用
        Blueprints.save(player.serverLevel(), id, min, size, player.getGameProfile().getName());
        try {
            ExternalBlueprints.writeMeta(id, trimmed, category);
        } catch (java.io.IOException e) {
            org.slf4j.LoggerFactory.getLogger("lordera/blueprints").error("Could not write blueprint description {}", id, e);
        }
        types.put(new BuildingType(id, trimmed, id, category, size));
        BuildingSync.sendTypes(player.server);
        tell(player, "saved", trimmed);
    }

    /** 从名称中获取一个资源位置安全的ID ("无拉丁字母的名称_N" build_N). */
    private static ResourceLocation uniqueId(BuildingTypes types, String name) {
        String base = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_").replaceAll("^_+|_+$", "");
        if (base.isEmpty()) {
            base = "building";
        }
        String path = base;
        path = "buildings/" + path;
        String first = path;
        for (int n = 2; types.contains(ResourceLocation.fromNamespaceAndPath(ExternalBlueprints.NAMESPACE, path))
                || java.nio.file.Files.exists(ExternalBlueprints.file(ResourceLocation.fromNamespaceAndPath(ExternalBlueprints.NAMESPACE, path))); n++) {
            path = first + "_" + n;
        }
        return ResourceLocation.fromNamespaceAndPath(ExternalBlueprints.NAMESPACE, path);
    }

    private static void tell(Player player, String key, Object... args) {
        player.displayClientMessage(Component.translatable("message.gdynworld.wand." + key, args), true);
    }

    private static String format(BlockPos pos) {
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }
}
