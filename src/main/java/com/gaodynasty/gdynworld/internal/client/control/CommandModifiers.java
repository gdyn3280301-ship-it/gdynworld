package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.client.ClientInputs;
import net.minecraft.Util;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 命令修饰槽的通用按法（按键可在原版「控制」设置里改，默认小键盘 0～3）：
 * <ul>
 *   <li>短按（松开前不到 {@value #HOLD_MILLIS} 毫秒）：给下一个命令，再短按一次取消；</li>
 *   <li>长按：按住期间发的命令都带上；</li>
 *   <li>几个槽可以同时生效。</li>
 * </ul>
 * 内核不定义槽的含义：每个槽给哪个修饰 ID、怎么显示，由客户端脚本定（{@code ClientInputs.modifier}、{@code ClientView.activeModifierSlots}）。
 * 没绑修饰的槽按了也没用。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class CommandModifiers {
    static final long HOLD_MILLIS = 250;

    /** 短按过、等着下一个命令用的槽。 */
    private static final boolean[] ARMED = new boolean[ClientInputs.SLOTS];
    /** 正按着的槽按下的时刻（-1 = 没按）。 */
    private static final long[] DOWN = {-1, -1, -1, -1};
    private static final boolean[] USED_WHILE_DOWN = new boolean[ClientInputs.SLOTS];

    private CommandModifiers() {}

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        if (!(net.minecraft.client.Minecraft.getInstance().screen instanceof ControlLayer)) {
            java.util.Arrays.fill(DOWN, -1);
            return;
        }
        long now = Util.getMillis();
        for (int i = 0; i < ClientInputs.SLOTS; i++) {
            if (ClientInputs.modifier(i) == null) {
                ARMED[i] = false;
                DOWN[i] = -1;
                continue;   // 没绑修饰的槽没用
            }
            boolean held = ControlModeKeys.isHeld(ControlModeKeys.MODIFIER_SLOTS[i]);
            if (held && DOWN[i] < 0) {
                DOWN[i] = now;
                USED_WHILE_DOWN[i] = false;
            } else if (!held && DOWN[i] >= 0) {
                if (!USED_WHILE_DOWN[i] && now - DOWN[i] < HOLD_MILLIS) {
                    ARMED[i] = !ARMED[i];   // 短按：给下一个命令（再按一次取消）
                }
                DOWN[i] = -1;
            }
        }
    }

    /** 现在生效的槽：短按过的 + 长按着的。 */
    public static Set<Integer> activeSlots() {
        Set<Integer> out = new LinkedHashSet<>();
        for (int i = 0; i < ClientInputs.SLOTS; i++) {
            if (ClientInputs.modifier(i) != null && (ARMED[i] || DOWN[i] >= 0)) {   // 按下就算（长按期间一直有，显示也立刻出来）
                out.add(i);
            }
        }
        return out;
    }

    /** 现在生效的修饰 ID。 */
    public static Set<String> active() {
        Set<String> out = new LinkedHashSet<>();
        for (int slot : activeSlots()) {
            out.add(ClientInputs.modifier(slot));
        }
        return out;
    }

    /** 发了一个命令：短按的用掉了。 */
    static void consumed() {
        java.util.Arrays.fill(ARMED, false);
        for (int i = 0; i < DOWN.length; i++) {
            if (DOWN[i] >= 0) {
                USED_WHILE_DOWN[i] = true;
            }
        }
    }
}
