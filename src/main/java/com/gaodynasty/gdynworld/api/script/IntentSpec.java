package com.gaodynasty.gdynworld.api.script;

import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

/**
 * 一种预告的声明：形状、标签、外观、谁看得见。写成脚本类里的静态常量，所有施放共享一份，运行时只有位置和时间在变
 * （见 {@link Intents}）。同一个 ID 再 {@code of} 一次就是换掉（重载脚本时）。
 * <pre>{@code
 * static final IntentSpec SLAM = IntentSpec.of("mymod:slam")
 *         .shape(IntentShapes.circle(4))
 *         .tags(SkillTags.AREA, SkillTags.UNAVOIDABLE)
 *         .color(0xFFFF4020);                                     // 默认外观：地面红圈从里往外填满
 * static final IntentSpec BOLT = IntentSpec.of("mymod:bolt")
 *         .shape(IntentShapes.line(20, 0.5)).tags(SkillTags.RANGED, SkillTags.PROJECTILE)
 *         .look("server:my_bolt_warn", Shaders.beam(0.5).color(0x40C0FF));   // 自己的着色器（Progress = 预告进度）
 * static final IntentSpec AMBUSH = IntentSpec.of("mymod:ambush")
 *         .shape(IntentShapes.circle(3)).visibleTo(IntentSpec.Visible.CASTER_SIDE);  // 只有自己人看得见，AI 照样知道
 * }</pre>
 */
public final class IntentSpec {
    /** 谁看得见（只影响画面；AI 知不知道看 {@link #hiddenFromAi}）。 */
    public enum Visible {
        /** 附近的玩家都看得见。 */
        ALL,
        /** 施放者自己和盟友。 */
        CASTER_SIDE,
        /** 被打到的人（在范围里的、目标本人）。 */
        TARGETED,
        /** 都看不见。 */
        NONE
    }

    private static final Map<String, Integer> INDEX = new HashMap<>();
    private static final List<IntentSpec> SPECS = new ArrayList<>();

    final String id;
    final int index;
    int version;
    IntentShape shape = IntentShapes.circle(2);
    TagSet tags = TagSet.EMPTY;
    @Nullable
    String shader;
    @Nullable
    Shaders.Look look;
    String clientLook = "";
    int color = 0xFFFF3B30;
    Visible visible = Visible.ALL;
    @Nullable
    BiPredicate<Intent, ServerPlayer> visibleIf;
    boolean aiSees = true;

    private IntentSpec(String id, int index) {
        this.id = id;
        this.index = index;
    }

    public static synchronized IntentSpec of(String id) {
        Integer i = INDEX.get(id);
        if (i == null) {
            i = SPECS.size();
            INDEX.put(id, i);
            SPECS.add(null);
        }
        IntentSpec s = new IntentSpec(id, i);
        IntentSpec old = SPECS.get(i);
        s.version = old != null ? old.version + 1 : 0;
        SPECS.set(i, s);
        return s;
    }

    public IntentSpec shape(IntentShape shape) {
        this.shape = shape;
        return changed();
    }

    public IntentSpec tags(String... tags) {
        return tags(TagSet.of(tags));
    }

    public IntentSpec tags(TagSet tags) {
        this.tags = tags;
        return changed();
    }

    /** 用自己的着色器画（任何 {@link Shaders} 形状；线会画成从 at 到终点的光束）。着色器里 {@code Progress} 是预告进度。 */
    public IntentSpec look(String shader, Shaders.Look look) {
        this.shader = shader;
        this.look = look;
        this.clientLook = "";
        return changed();
    }

    /** 交给客户端脚本画：{@code ClientIntents.look(id, ...)} 登记的那个。 */
    public IntentSpec look(String clientLook) {
        this.shader = null;
        this.look = null;
        this.clientLook = clientLook;
        return changed();
    }

    /** 不画（客户端还是知道，HUD 之类可以自己用）。 */
    public IntentSpec noLook() {
        return look("lordera:none");
    }

    /** 默认外观的颜色（ARGB；透明度 0 时按不透明）。 */
    public IntentSpec color(int argb) {
        this.color = (argb >>> 24) == 0 ? 0xFF000000 | argb : argb;
        return changed();
    }

    public IntentSpec visibleTo(Visible who) {
        this.visible = who;
        return changed();
    }

    /** 再加一条按每个玩家的判断（和 {@link Visible} 都成立才看得见）。 */
    public IntentSpec visibleTo(BiPredicate<Intent, ServerPlayer> who) {
        this.visibleIf = who;
        return changed();
    }

    /** AI 不知道（不调 {@code onThreat}）：偷袭、陷阱。 */
    public IntentSpec hiddenFromAi() {
        this.aiSees = false;
        return changed();
    }

    private IntentSpec changed() {
        version++;
        return this;
    }

    public String id() {
        return id;
    }

    public IntentShape shape() {
        return shape;
    }

    public TagSet tags() {
        return tags;
    }

    public boolean hasTag(String tag) {
        return tags.has(tag);
    }

    public int color() {
        return color;
    }

    public Visible visible() {
        return visible;
    }

    public boolean aiSees() {
        return aiSees;
    }

    // ---- 引擎用 ----

    public int index() {
        return index;
    }

    public int version() {
        return version;
    }

    @Nullable
    public String shader() {
        return shader;
    }

    @Nullable
    public Shaders.Look look() {
        return look;
    }

    public String clientLook() {
        return clientLook;
    }

    @Nullable
    public BiPredicate<Intent, ServerPlayer> visibleIf() {
        return visibleIf;
    }
}
