package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.player.PlayerControlClient;
import com.gaodynasty.gdynworld.internal.client.player.PlayerSkillInput;
import com.gaodynasty.gdynworld.internal.player.PlayerControl;
import com.gaodynasty.gdynworld.internal.script.PlayerSkills;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * 客户端脚本用：本机玩家自己的技能（玩家脚本里的 {@code @Effect}，服务端变了才同步过来）。核心只给数据和操作，
 * 技能栏、技能界面怎么画由客户端脚本决定（内置 {@code core:PlayerHud}）。
 * <ul>
 *   <li>{@link #list()}：全部技能（名字、颜色、冷却、不能放的原因）；</li>
 *   <li>技能槽：技能槽分页（每页 {@link #PAGE_SIZE} 个、{@link #PAGES} 页，技能键默认 Alt + 1～6、反引号切页）放哪个技能，{@link #assign} 改，本机记住；没指定的槽按技能顺序补；</li>
 *   <li>{@link #cast(String)}：按准星目标放（64 格内的实体优先，否则方块）；</li>
 *   <li>{@link #legsLocked()} / {@link #handsLocked()} / {@link #path()}：行为树占着哪些部位、正在自动走的路线。</li>
 * </ul>
 */
public final class ClientPlayerSkills {
    /** 一页几个槽（对应几个技能键）、几页、一共几个槽。排版全在客户端脚本（内置 {@code core:PlayerHud}）。 */
    public static final int PAGE_SIZE = 6, PAGES = 2, SLOTS = PAGE_SIZE * PAGES;
    private static int page;
    private static final double REACH = 64.0;

    /** 一个技能：键（{@code 脚本.技能}）、名字语言键、颜色、冷却还差 / 一轮、是不是计时冷却、不能放的原因（能放是空串）。 */
    public record Skill(String key, String label, int color, int left, int total, boolean timed, String reason) {
        public boolean ready() {
            return reason.isEmpty();
        }
    }

    private static List<Skill> skills = List.of();
    private static int version;
    private static final String[] SLOT_KEYS = new String[SLOTS];
    private static boolean slotsLoaded;

    private ClientPlayerSkills() {}

    /** 引擎用：服务端发来的。 */
    public static void receive(List<PlayerSkills.Entry> list) {
        List<Skill> out = new ArrayList<>(list.size());
        for (PlayerSkills.Entry e : list) {
            out.add(new Skill(e.key(), e.label(), e.color(), e.left(), e.total(), e.timed(), e.reason()));
        }
        skills = List.copyOf(out);
        version++;
    }

    /** 引擎用：退服或切世界时清空客户端缓存的玩家技能栏。 */
    public static void clear() {
        skills = List.of();
        version++;
    }

    public static List<Skill> list() {
        return skills;
    }

    /** 列表变一次加一（界面据此刷新）。 */
    public static int version() {
        return version;
    }

    @Nullable
    public static Skill get(String key) {
        for (Skill s : skills) {
            if (s.key().equals(key)) {
                return s;
            }
        }
        return null;
    }

    // ---- 技能槽 ----

    /** 第 {@code slot} 个技能键现在放的技能（没有是 null）：指定过且还在的用指定的，否则按顺序取还没进槽的。 */
    @Nullable
    public static Skill slot(int slot) {
        loadSlots();
        if (slot < 0 || slot >= SLOTS) {
            return null;
        }
        if (SLOT_KEYS[slot] != null) {
            Skill s = get(SLOT_KEYS[slot]);
            if (s != null) {
                return s;
            }
        }
        int free = 0;
        for (int i = 0; i < slot; i++) {
            if (SLOT_KEYS[i] == null || get(SLOT_KEYS[i]) == null) {
                free++;
            }
        }
        for (Skill s : skills) {
            if (assigned(s.key())) {
                continue;
            }
            if (free-- == 0) {
                return s;
            }
        }
        return null;
    }

    private static boolean assigned(String key) {
        for (String k : SLOT_KEYS) {
            if (key.equals(k) && get(k) != null) {
                return true;
            }
        }
        return false;
    }

    /** 把技能放进槽（null 清空这个槽）；同一个技能只在一个槽里。本机记住。 */
    public static void assign(int slot, @Nullable String key) {
        loadSlots();
        if (slot < 0 || slot >= SLOTS) {
            return;
        }
        for (int i = 0; i < SLOTS; i++) {
            if (key != null && key.equals(SLOT_KEYS[i])) {
                SLOT_KEYS[i] = null;
            }
        }
        SLOT_KEYS[slot] = key;
        saveSlots();
        version++;
    }

    /** 技能名字：脚本语言表优先（玩家脚本的文字在脚本的 lang 里），没有用技能 ID。 */
    public static net.minecraft.network.chat.Component name(Skill s) {
        return com.gaodynasty.gdynworld.internal.client.script.ScriptText.skillName(s.key());
    }

    /** 技能说明（脚本没写是 null）。 */
    @Nullable
    public static net.minecraft.network.chat.Component description(Skill s) {
        return com.gaodynasty.gdynworld.internal.client.script.ScriptText.skillDescription(s.key());
    }

    /** 按键的短写（放在 20 像素宽的槽上）：修饰键取首字母，比如 Alt + 1 写成「A1」。 */
    public static String shortLabel(KeyMapping key) {
        String base = key.getKey().getDisplayName().getString();
        if (base.length() > 3) {
            base = base.substring(0, 3);
        }
        return switch (key.getKeyModifier()) {
            case ALT -> "A" + base;
            case CONTROL -> "C" + base;
            case SHIFT -> "S" + base;
            default -> base;
        };
    }

    /** 第几个槽对应的技能键（显示按键名用；每页同一套键）。 */
    public static KeyMapping slotKey(int slot) {
        return PlayerSkillInput.KEYS[Math.floorMod(slot, PAGE_SIZE)];
    }

    /** 现在是第几页（0 起）。 */
    public static int page() {
        return page;
    }

    public static void setPage(int p) {
        page = Math.floorMod(p, PAGES);
        version++;
    }

    public static void nextPage() {
        setPage(page + 1);
    }

    /** 切页的键（默认反引号）。 */
    public static KeyMapping pageKey() {
        return PlayerSkillInput.PAGE;
    }

    /** 打开技能界面的键（默认鼠标侧键 5）。 */
    public static KeyMapping menuKey() {
        return PlayerSkillInput.MENU;
    }

    public static void castSlot(int slot) {
        Skill s = slot(slot);
        if (s != null) {
            cast(s.key());
        }
    }

    // ---- 放 ----

    /** 按准星目标放这个技能（不能放时服务端回原因）。 */
    public static void cast(String key) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        int index = -1;
        for (int i = 0; i < skills.size(); i++) {
            if (skills.get(i).key().equals(key)) {
                index = i;
            }
        }
        if (index < 0) {
            return;
        }
        var player = mc.player;
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(true);
        Vec3 eye = player.getEyePosition(partial);
        Vec3 look = player.getViewVector(partial);
        HitResult block = player.pick(REACH, partial, false);
        double reach = block.getType() == HitResult.Type.MISS ? REACH : block.getLocation().distanceTo(eye);
        AABB box = player.getBoundingBox().expandTowards(look.scale(reach)).inflate(1.0);
        EntityHitResult entity = ProjectileUtil.getEntityHitResult(player, eye, eye.add(look.scale(reach)), box,
                e -> e instanceof LivingEntity && !e.isSpectator() && e.isPickable(), reach * reach);
        Entity hitEntity = entity != null ? entity.getEntity() : softTarget(partial);   // 没指中：吸附准星附近的敌人
        Vec3 hit = entity != null ? entity.getLocation() : hitEntity != null ? hitEntity.getBoundingBox().getCenter() : block.getType() == HitResult.Type.MISS ? eye.add(look.scale(REACH)) : block.getLocation();
        PacketDistributor.sendToServer(new PlayerSkills.CastPayload(index, hitEntity != null ? hitEntity.getId() : -1, hit));
    }

    /** 软锁的角度：准星视线这么多度以内的敌人算指中（余弦）。 */
    private static final double SOFT_COS = Math.cos(Math.toRadians(13));

    /**
     * 软锁：准星没直接指中实体时，视线 ±13° 内、看得见、离准星最近（角度最小）的敌人（原版敌对生物、敌对阵营的 NPC）；
     * 没有是 null。客户端脚本可以每帧调它给软锁目标画提示框。
     */
    @Nullable
    public static LivingEntity softTarget(float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return null;
        }
        var player = mc.player;
        Vec3 eye = player.getEyePosition(partial);
        Vec3 look = player.getViewVector(partial);
        LivingEntity best = null;
        double bestCos = SOFT_COS;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity living) || e == player || !living.isAlive() || e.isSpectator()
                    || !(e instanceof net.minecraft.world.entity.monster.Enemy
                    || e instanceof com.gaodynasty.gdynworld.internal.npc.GdynNpc npc
                    && com.gaodynasty.gdynworld.internal.client.control.UnitTags.isEnemyNpc(npc))) {
                continue;
            }
            Vec3 to = e.getBoundingBox().getCenter().subtract(eye);
            double d = to.length();
            if (d > REACH || d < 1.0E-3) {
                continue;
            }
            double cos = to.dot(look) / d;
            if (cos <= bestCos) {
                continue;
            }
            var clip = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, eye.add(to), net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, player));
            if (clip.getType() != HitResult.Type.MISS) {
                continue;   // 隔着墙
            }
            best = living;
            bestCos = cos;
        }
        return best;
    }

    /** 中止行为树里正在做的事（自动走、读条……）。 */
    public static void cancel() {
        PacketDistributor.sendToServer(new PlayerControl.CancelPayload());
    }

    // ---- 行为树占着的部位 ----

    public static boolean legsLocked() {
        return PlayerControlClient.legs();
    }

    public static boolean handsLocked() {
        return PlayerControlClient.hands();
    }

    /** 正在自动走的路线（没有是空的）和走到第几个点。 */
    public static List<Vec3> path() {
        return PlayerControlClient.path();
    }

    public static int pathIndex() {
        return PlayerControlClient.pathIndex();
    }

    // ---- 本机记住技能槽 ----

    private static Path slotsFile() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("gdynworld-player-slots.properties");
    }

    private static void loadSlots() {
        if (slotsLoaded) {
            return;
        }
        slotsLoaded = true;
        Path f = slotsFile();
        if (!Files.isRegularFile(f)) {
            return;
        }
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(f)) {
            p.load(r);
        } catch (IOException ignored) {
            return;
        }
        for (int i = 0; i < SLOTS; i++) {
            String v = p.getProperty("slot" + i);
            SLOT_KEYS[i] = v == null || v.isEmpty() ? null : v;
        }
    }

    private static void saveSlots() {
        Properties p = new Properties();
        for (int i = 0; i < SLOTS; i++) {
            p.setProperty("slot" + i, SLOT_KEYS[i] == null ? "" : SLOT_KEYS[i]);
        }
        try {
            Files.createDirectories(slotsFile().getParent());
            try (Writer w = Files.newBufferedWriter(slotsFile())) {
                p.store(w, "Lord Era player skill slots");
            }
        } catch (IOException ignored) {
        }
    }
}
