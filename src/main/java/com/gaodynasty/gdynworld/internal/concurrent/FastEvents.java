package com.gaodynasty.gdynworld.internal.concurrent;

import net.neoforged.bus.api.Event;
import net.neoforged.bus.EventBus;
import net.neoforged.bus.ListenerList;
import net.neoforged.neoforge.common.NeoForge;

/** Gameplay bus only. Unknown implementations and inaccessible listener lists require normal dispatch.
 * A gate retains the live list, never a cached listener count. ClassValue permits script class unloading. */
public final class FastEvents {
    private FastEvents() {}

    public static final class Gate {
        private final ListenerList list;
        private Gate(ListenerList list) { this.list = list; }
        public boolean hasListeners() { return list == null || list.getListeners().length != 0; }
    }

    private static final ClassValue<Gate> GATES = new ClassValue<>() {
        @Override protected Gate computeValue(Class<?> event) {
            try {
                if (NeoForge.EVENT_BUS.getClass() == EventBus.class) {
                    var getter = EventBus.class.getDeclaredMethod("getListenerList", Class.class);
                    if (getter.trySetAccessible()) return new Gate((ListenerList)getter.invoke(NeoForge.EVENT_BUS, event));
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                // Fall through to regular dispatch.
            }
            return new Gate(null);
        }
    };

    public static Gate gate(Class<? extends Event> event) { return GATES.get(event); }
    public static boolean hasListeners(Class<? extends Event> event) { return gate(event).hasListeners(); }

    public static final Gate DESPAWN = gate(net.neoforged.neoforge.event.entity.living.MobDespawnEvent.class);
    public static final Gate BREATHE = gate(net.neoforged.neoforge.event.entity.living.LivingBreatheEvent.class);
    public static final Gate GRIEF = gate(net.neoforged.neoforge.event.entity.EntityMobGriefingEvent.class);
    public static final Gate PRE = gate(net.neoforged.neoforge.event.tick.EntityTickEvent.Pre.class);
}
