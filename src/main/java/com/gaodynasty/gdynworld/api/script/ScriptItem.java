package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.content.ContentSlots;
import com.gaodynasty.gdynworld.internal.slot.content.ContentSpec;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 脚本物品：游戏运行中新加、热改的物品（占一个物品空位，见 {@code /lordera slots}）。写在任何脚本类里的静态常量：
 * <pre>{@code
 * static final ScriptItem WAND = ScriptItem.define("mypack:storm_wand")
 *         .geo("local:items/storm_wand")                 // 3D：gdynworld/packs/local/assets/items/storm_wand.geo.json + .png
 *         .shader("local:wand_glow", 0xFF66CCFF)          // 再叠一层着色器特效（开光影包时不画）
 *         .glint().stackSize(1).durability(300).rarity(Rarity.EPIC)
 *         .onUse((level, player, hand, stack) -> { ...; return InteractionResult.SUCCESS; });
 * static final ScriptItem RUBY = ScriptItem.define("mypack:ruby").texture("local:items/ruby");   // 平面贴图（有 .png.mcmeta 就是动画）
 * }</pre>
 * 外观（选一种）：{@link #texture} 平面（多张 = 多层）、{@link #handheld} 武器握法、{@link #model} Java 模型 json（Blockbench 导出，
 * 或内置模型 ID）、{@link #obj} OBJ、{@link #geo} 3D 几何体；可以加 {@link #emissive} 自发光、{@link #shader} 着色器、{@link #glint} 附魔光效。
 * <p>
 * 名字在脚本语言表 {@code item.命名空间.名字}。性质（堆叠、耐久、食物……）是原版物品组件，改了以后已经在世界里的物品也马上按新的算。
 * 换贴图只要改文件：贴图尺寸、透明轮廓没变时客户端原地改图集（不卡），否则重载一次资源。
 * 物品拿法：{@link #stack}、{@code /lordera give}、创造栏「脚本内容」页。
 */
public final class ScriptItem {
    @FunctionalInterface public interface Use { InteractionResult use(Level level, LivingEntity user, InteractionHand hand, ItemStack stack); }
    @FunctionalInterface public interface UseOn { InteractionResult use(UseOnContext context); }
    @FunctionalInterface public interface Hit { void hit(ItemStack stack, LivingEntity target, LivingEntity attacker); }
    @FunctionalInterface public interface Tick { void tick(ItemStack stack, Level level, Entity holder, int slot, boolean selected); }
    @FunctionalInterface public interface Finish { ItemStack finish(ItemStack stack, Level level, LivingEntity user); }
    @FunctionalInterface public interface Release { void release(ItemStack stack, Level level, LivingEntity user, int usedTicks); }
    @FunctionalInterface public interface Tooltip { void add(ItemStack stack, List<Component> lines); }

    private static final Map<UUID, Map<Item, Long>> ENTITY_COOLDOWNS = new ConcurrentHashMap<>();

    final String id;
    int look = ContentSpec.FLAT;
    final List<String> textures = new ArrayList<>();
    String model = "";
    boolean emissive;
    String renderType = "";
    String shader = "";
    int shaderColor = 0xFFFFFFFF;
    final DataComponentPatch.Builder components = DataComponentPatch.builder();
    private com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.Kind special;
    private net.minecraft.nbt.CompoundTag specialData = new net.minecraft.nbt.CompoundTag();
    @Nullable public java.util.function.Consumer<net.minecraft.world.entity.projectile.Projectile> onShoot;
    @Nullable public Use onUse;
    @Nullable public UseOn onUseOn;
    @Nullable public Hit onHit;
    @Nullable public Tick onTick;
    @Nullable public Finish onFinish;
    @Nullable public Release onRelease;
    @Nullable public Tooltip tooltip;
    public int useDuration;
    private boolean useFirst;
    public UseAnim useAnim = UseAnim.NONE;

    private ScriptItem(String id) {
        this.id = id;
    }

    /** ID 带命名空间（{@code mypack:ruby}），由脚本作者起，存档按它记住占的空位。 */
    public static ScriptItem define(String id) {
        if (id.indexOf(':') < 0) {
            throw new IllegalArgumentException("Script item id needs a namespace: " + id);
        }
        return new ScriptItem(id);
    }

    public String id() {
        return id;
    }

    public ScriptItem armor(ScriptArmor material, net.minecraft.world.item.ArmorItem.Type part) {
        special = com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.Kind.armor(part);
        specialData = new net.minecraft.nbt.CompoundTag();
        specialData.putString("material", material.id());
        return this;
    }

    public ScriptItem bow(int fullDrawTicks, float arrowSpeed) {
        return ranged(com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.Kind.BOW, fullDrawTicks, arrowSpeed);
    }

    public ScriptItem crossbow(int chargeTicks, float projectileSpeed) {
        return ranged(com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.Kind.CROSSBOW, chargeTicks, projectileSpeed);
    }

    private ScriptItem ranged(com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.Kind kind, int ticks, float speed) {
        if (ticks < 1 || ticks > 1200 || !Float.isFinite(speed) || speed <= 0) {
            throw new IllegalArgumentException("Invalid charge duration or projectile speed");
        }
        special = kind;
        specialData = new net.minecraft.nbt.CompoundTag();
        specialData.putInt("charge", ticks);
        specialData.putFloat("speed", speed);
        return this;
    }

    /** Additional textures after the idle frame, used for pull or blocking overrides. */
    public ScriptItem useFrames(String... frames) {
        var list = new net.minecraft.nbt.ListTag();
        for (String frame : frames) {
            list.add(net.minecraft.nbt.StringTag.valueOf(com.gaodynasty.gdynworld.internal.slot.AdditionalSlots.requireId(frame)));
        }
        specialData.put("frames", list);
        return this;
    }

    public ScriptItem onShoot(java.util.function.Consumer<net.minecraft.world.entity.projectile.Projectile> callback) {
        onShoot = callback;
        return this;
    }

    public ScriptItem shield() {
        special = com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.Kind.SHIELD;
        specialData = new net.minecraft.nbt.CompoundTag();
        return this;
    }

    public ScriptItem spawnEgg(String entityId, int shellColor, int spotColor) {
        special = com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.Kind.SPAWN_EGG;
        specialData = new net.minecraft.nbt.CompoundTag();
        specialData.putString("entity", com.gaodynasty.gdynworld.internal.slot.AdditionalSlots.requireId(entityId));
        specialData.putInt("shell", shellColor);
        specialData.putInt("spots", spotColor);
        return this;
    }

    public ScriptItem npcEgg(String category, String record, int shellColor, int spotColor) {
        spawnEgg("gdynworld:npc", shellColor, spotColor);
        specialData.putString("category", category);
        specialData.putString("record", record);
        return this;
    }

    /** Engine use. The choice of native item class determines the saved registry slot. */
    @Nullable
    public com.gaodynasty.gdynworld.internal.slot.content.SpecialItems.Kind specialKind() {
        return special;
    }

    public net.minecraft.nbt.CompoundTag specialData() {
        return specialData.copy();
    }

    // ---- 外观 ----

    /** 平面贴图（原版 {@code item/generated}），多张就是多层。外置 {@code local:items/x}（{@code gdynworld/packs/local/assets/items/x.png}）或内置贴图 ID。 */
    public ScriptItem texture(String... layers) {
        look = ContentSpec.FLAT;
        textures.clear();
        textures.addAll(List.of(layers));
        return this;
    }

    /** 像剑、镐那样斜着拿（原版 {@code item/handheld}）。 */
    public ScriptItem handheld() {
        look = ContentSpec.HANDHELD;
        return this;
    }

    /** Java 版模型 json：外置 {@code local:items/x}（{@code x.json}，里面引用的外置贴图、父模型一起下发），或内置模型 ID（{@code minecraft:item/diamond_sword}）。 */
    public ScriptItem model(String ref) {
        look = ContentSpec.MODEL;
        model = ref;
        return this;
    }

    /** OBJ 模型：外置 {@code local:items/x}（{@code x.obj}，材质 {@code .mtl} 放同目录，贴图写 {@code local:} 引用）。 */
    public ScriptItem obj(String ref) {
        look = ContentSpec.OBJ;
        model = ref;
        return this;
    }

    /** 3D 几何体（Blockbench 导出的 Bedrock {@code .geo.json}），贴图默认同名 {@code .png}。 */
    public ScriptItem geo(String ref) {
        look = ContentSpec.GEO;
        model = ref;
        textures.clear();
        textures.add(ref);
        return this;
    }

    /** 几何体换一张贴图。 */
    public ScriptItem geoTexture(String ref) {
        textures.clear();
        textures.add(ref);
        return this;
    }

    /** 自发光（暗处也是全亮；平面贴图全部层）。 */
    public ScriptItem emissive() {
        emissive = true;
        return this;
    }

    /** 半透明。 */
    public ScriptItem translucent() {
        renderType = "translucent";
        return this;
    }

    /** 叠一层着色器特效：服务端 {@code local:名字}（{@code gdynworld/packs/local/shaders/名字.fsh}）或资源包的模型着色器，颜色 ARGB。写法同 {@code ModelFx}（进度在 UV1）。 */
    public ScriptItem shader(String shaderId, int argb) {
        shader = shaderId;
        shaderColor = argb;
        return this;
    }

    // ---- 性质（原版物品组件） ----

    public <T> ScriptItem component(DataComponentType<T> type, T value) {
        components.set(type, value);
        return this;
    }

    public ScriptItem stackSize(int n) {
        return component(DataComponents.MAX_STACK_SIZE, Math.max(1, Math.min(99, n)));
    }

    /** 有耐久（同时堆叠变成 1）。 */
    public ScriptItem durability(int max) {
        component(DataComponents.MAX_STACK_SIZE, 1);
        component(DataComponents.DAMAGE, 0);
        return component(DataComponents.MAX_DAMAGE, max);
    }

    public ScriptItem food(int nutrition, float saturation) {
        return component(DataComponents.FOOD, new FoodProperties.Builder().nutrition(nutrition).saturationModifier(saturation).build());
    }

    public ScriptItem glint() {
        return component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
    }

    public ScriptItem rarity(Rarity r) {
        return component(DataComponents.RARITY, r);
    }

    // ---- 行为（只在服务端调；客户端按「有没有写」预测） ----

    public ScriptItem onUse(Use f) {
        onUse = f;
        return this;
    }

    public ScriptItem onUseOn(UseOn f) {
        onUseOn = f;
        return this;
    }

    /**
     * 右键点方块时物品先生效，方块自己的反应（开箱子、坐上车、拉拉杆）不发生。工具类的物品用。
     * 点船上的方块时，玩家的位置、视线、所在世界都是真的，直接 {@code Bodies.ray} 就能找到物体；{@code ctx} 里的方块坐标仍是船上那份。
     */
    public ScriptItem useFirst(boolean on) {
        useFirst = on;
        return this;
    }

    public ScriptItem onHit(Hit f) {
        onHit = f;
        return this;
    }

    public ScriptItem onTick(Tick f) {
        onTick = f;
        return this;
    }

    /** 吃完 / 用完（食物、{@code onUse} 开始的持续使用）。 */
    public ScriptItem onFinish(Finish f) {
        onFinish = f;
        return this;
    }

    /** 持续按住使用的最大刻数（配合 {@link #onRelease} 或 {@link #onFinish} 实现蓄力武器）。 */
    public ScriptItem useDuration(int ticks) {
        this.useDuration = Math.max(0, ticks);
        return this;
    }

    /** 按住使用时的原版动画（如 {@code UseAnim.BOW}、{@code UseAnim.SPEAR}、{@code UseAnim.SPYGLASS}）。 */
    public ScriptItem useAnim(UseAnim anim) {
        this.useAnim = anim != null ? anim : UseAnim.NONE;
        return this;
    }

    /** 按住右键蓄力后松手时回调（{@code usedTicks} 为已按住的刻数）。 */
    public ScriptItem onRelease(Release f) {
        onRelease = f;
        return this;
    }

    public ScriptItem tooltip(Tooltip f) {
        tooltip = f;
        return this;
    }

    // ---- 统一冷却（玩家走原版 getCooldowns，NPC/生物走服务端轻量表） ----

    public static void cooldown(LivingEntity user, ItemStack stack, int ticks) {
        if (user == null || stack.isEmpty() || ticks <= 0) return;
        if (user instanceof Player p) {
            p.getCooldowns().addCooldown(stack.getItem(), ticks);
        } else {
            ENTITY_COOLDOWNS.computeIfAbsent(user.getUUID(), k -> new ConcurrentHashMap<>())
                    .put(stack.getItem(), user.level().getGameTime() + ticks);
        }
    }

    public static boolean onCooldown(LivingEntity user, ItemStack stack) {
        if (user == null || stack.isEmpty()) return false;
        if (user instanceof Player p) {
            return p.getCooldowns().isOnCooldown(stack.getItem());
        }
        Map<Item, Long> map = ENTITY_COOLDOWNS.get(user.getUUID());
        if (map == null) return false;
        Long until = map.get(stack.getItem());
        if (until == null) return false;
        if (user.level().getGameTime() >= until) {
            map.remove(stack.getItem());
            return false;
        }
        return true;
    }

    public static void clearCooldowns() {
        ENTITY_COOLDOWNS.clear();
    }

    // ---- 用 ----

    /** 一堆这个物品（还没占到空位时是空物品）。 */
    public ItemStack stack(int count) {
        Item item = ContentSlots.itemOf(id);
        return item != null ? new ItemStack(item, count) : ItemStack.EMPTY;
    }

    public ItemStack stack() {
        return stack(1);
    }

    public boolean is(ItemStack stack) {
        return ContentSlots.idOf(stack.getItem()) instanceof String s && s.equals(id);
    }

    /** 按 ID 拿一堆（别的脚本不用引用定义它的类：{@code ScriptItem.stackOf("mypack:ruby", 3)}），脚本方块的 ID 也行。没有这个 ID 是空物品。 */
    public static ItemStack stackOf(String id, int count) {
        Item item = ContentSlots.itemOf(id);
        return item != null ? new ItemStack(item, count) : ItemStack.EMPTY;
    }

    /** 这堆是哪个脚本物品 / 方块（不是返回 null）。 */
    @Nullable
    public static String idOf(ItemStack stack) {
        return ContentSlots.idOf(stack.getItem());
    }

    /** 引擎用。 */
    public ContentSpec spec() {
        return new ContentSpec(id, look, List.copyOf(textures), model, emissive, renderType, shader, shaderColor, false, 0, 0, "", false,
                "", List.of(), onUse != null || onUseOn != null || useDuration > 0, useFirst, components.build(), false, 0, List.of(), false, List.of());
    }
}
