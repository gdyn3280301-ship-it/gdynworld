package com.gaodynasty.lordera.creation;

import com.gaodynasty.gdynworld.api.script.Portals;
import com.gaodynasty.gdynworld.api.script.Portals.Portal;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Server-owned editing sessions. Only finished pairs consume portal slots. */
@EventBusSubscriber(modid = CreationExpansion.MOD_ID)
public final class PortalWand extends Item {
    private static final String KEY = "message.lordera_creation.portal.";
    private static final Map<UUID, Draft> EDITORS = new HashMap<>();
    private static final String[] ACTIONS = {"scale","undo","clear","next","end","close",
            "left","right","down","up","back","forward","yawminus","yawplus","pitchminus","pitchplus","rollminus","rollplus","flip","restore"};

    private record Plane(Vec3 center, Vec3 normal, Vec3 up, double width, double height) {
        Portal open(ServerLevel level) { return Portals.open(level, center, normal, up, width, height); }
    }

    private record Pair(Portal a, Portal b) {
        boolean linked() {
            return a.open() && b.open() && b.equals(a.other()) && a.equals(b.other());
        }
        boolean owns(Portal end) { return a.equals(end) || b.equals(end); }
    }

    private static final class Draft {
        ServerLevel level;
        Vec3 first, second;
        Plane entrance;
        boolean scale;
        final List<Pair> pairs = new ArrayList<>();
        Portal selected;

        void clear() { first = second = null; entrance = null; }
        void visit(ServerLevel current) {
            if (level != current) {
                clear();
                selected = null;
                level = current;
            }
            pairs.removeIf(pair -> !pair.linked());
            if (selected != null && pairs.stream().noneMatch(pair -> pair.owns(selected))) selected = null;
            if (selected != null) scale = selected.resizing();
        }
    }

    public PortalWand(Properties properties) { super(properties); }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable(KEY+"tip").withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable(KEY+"edit").withStyle(ChatFormatting.GRAY));
    }

    @Override public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        if (context.getPlayer() instanceof ServerPlayer p && context.getLevel() == p.serverLevel())
            click(p, snap(context.getClickLocation(), 1));
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer p) click(p, snap(p.getEyePosition().add(p.getLookAngle().scale(3)), 16));
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }

    private static Vec3 snap(Vec3 p, double n) {
        return new Vec3(Math.floor(p.x*n+.5)/n, Math.floor(p.y*n+.5)/n, Math.floor(p.z*n+.5)/n);
    }

    private static void say(ServerPlayer p, String key, Object... args) {
        p.displayClientMessage(Component.translatable(KEY+key, args), true);
    }

    private static Draft editor(ServerPlayer p) {
        if ((!p.isCreative() && !p.hasPermissions(2)) || !p.isHolding(CreationExpansion.PORTAL_WAND.get())) {
            say(p, "denied");
            return null;
        }
        Draft draft = EDITORS.computeIfAbsent(p.getUUID(), ignored -> new Draft());
        draft.visit(p.serverLevel());
        return draft;
    }

    private static void click(ServerPlayer p, Vec3 point) {
        Draft d = editor(p);
        if (d == null) return;
        if (p.isShiftKeyDown()) { menu(p,d); return; }
        if (p.getEyePosition().distanceToSqr(point) > Math.pow(p.blockInteractionRange()+1.5, 2)) return;
        if (d.first == null) {
            d.first = point;
            say(p,"second");
            return;
        }
        if (d.second == null) {
            double w = d.first.distanceTo(point);
            if (w < .25 || w > 16) { say(p,"invalid"); return; }
            d.second = point;
            say(p,"third");
            return;
        }
        Vec3 edge = d.second.subtract(d.first), side = edge.normalize();
        Vec3 delta = point.subtract(d.first);
        Vec3 vertical = delta.subtract(side.scale(delta.dot(side)));
        double h = vertical.length();
        if (h < .25 || h > 16) { say(p,"invalid"); return; }
        Vec3 up = vertical.normalize(), n = side.cross(up).normalize();
        Vec3 center = d.first.add(edge.add(vertical).scale(.5));
        if (p.getEyePosition().subtract(center).dot(n) < 0) n = n.scale(-1);
        Plane plane = new Plane(center.add(n.scale(.02)), n, up, edge.length(), h);
        if (d.entrance == null) {
            d.entrance = plane;
            d.first = d.second = null;
            say(p,"exit");
            return;
        }
        if (center.distanceToSqr(d.entrance.center) < .01) { say(p,"overlap"); return; }
        Portal a = d.entrance.open(d.level);
        if (a == null) { say(p,"limit"); return; }
        Portal b = plane.open(d.level);
        if (b == null) { a.close(); say(p,"limit"); return; }
        a.link(b);
        a.resize(d.scale);
        b.resize(d.scale);
        d.pairs.add(new Pair(a,b));
        d.selected = a;
        d.clear();
        status(p,d);
    }

    private static void status(ServerPlayer p, Draft d) {
        Portal a = d.selected, b = a == null ? null : a.other();
        if (b == null) { say(p,d.scale ? "enabled" : "disabled"); return; }
        double factor = d.scale ? Math.sqrt(b.width()*b.height()/(a.width()*a.height())) : 1;
        say(p,"status",round(a.width()),round(a.height()),round(b.width()),round(b.height()),
                Component.translatable(KEY+(d.scale ? "enabled" : "disabled")),round(factor));
    }

    private static double round(double x) { return Math.round(x*1000)/1000.0; }

    private static void menu(ServerPlayer p, Draft d) {
        p.sendSystemMessage(Component.translatable(KEY+"edit").withStyle(ChatFormatting.AQUA));
        for (int i=0; i<ACTIONS.length;) {
            var line = Component.empty();
            int end = Math.min(i+6,ACTIONS.length);
            while (i < end) {
                String action = ACTIONS[i++];
                line.append(Component.translatable(KEY+action).withStyle(s -> s.withColor(ChatFormatting.GOLD)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/portalwand "+action)))).append(" ");
            }
            p.sendSystemMessage(line);
        }
        status(p,d);
    }

    @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
        var root = Commands.literal("portalwand").executes(c -> {
            ServerPlayer p = c.getSource().getPlayerOrException();
            Draft d = editor(p);
            if (d == null) return 0;
            menu(p,d);
            return 1;
        });
        for (String action : ACTIONS) root.then(Commands.literal(action).executes(c ->
                adjust(c.getSource().getPlayerOrException(),action)));
        event.getDispatcher().register(root);
    }

    private static int adjust(ServerPlayer p, String action) {
        Draft d = editor(p);
        if (d == null) return 0;
        Portal a = d.selected;
        switch (action) {
            case "restore" -> { Portals.resetScale(p); say(p,"restored"); return 1; }
            case "clear" -> { d.clear(); say(p,"cleared"); return 1; }
            case "undo" -> {
                if (d.second != null) d.second = null;
                else if (d.first != null) d.first = null;
                else d.entrance = null;
                say(p,"undone");
                return 1;
            }
            case "next" -> {
                int start = -1;
                for (int i=0; i<d.pairs.size(); i++) if (d.pairs.get(i).owns(a)) { start = i; break; }
                for (int i=1; i<=d.pairs.size(); i++) {
                    Portal other = d.pairs.get((start+i)%d.pairs.size()).a;
                    if (other.level() == d.level) { d.selected = other; break; }
                }
            }
            case "scale" -> {
                d.scale = !d.scale;
                if (a != null) { a.resize(d.scale); a.other().resize(d.scale); }
                status(p,d);
                return 1;
            }
            default -> {
                if (a == null) { say(p,"none"); return 0; }
                if (action.equals("end")) d.selected = a.other();
                else if (action.equals("close")) {
                    Portal other = a.other();
                    a.close();
                    other.close();
                    d.selected = null;
                    say(p,"closed");
                    return 1;
                } else transform(a,action);
            }
        }
        if (d.selected == null) { say(p,"none"); return 0; }
        d.scale = d.selected.resizing();
        status(p,d);
        return 1;
    }

    private static void transform(Portal a, String action) {
        Vec3 n = a.normal(), u = a.up(), x = u.cross(n).normalize();
        double step = 1.0/16;
        double angle = Math.toRadians(action.endsWith("minus") ? -15 : 15);
        double c = Math.cos(angle), s = Math.sin(angle);
        switch (action) {
            case "left", "right" -> a.move(a.center().add(x.scale(action.equals("left") ? -step : step)),0);
            case "up", "down" -> a.move(a.center().add(u.scale(action.equals("down") ? -step : step)),0);
            case "back", "forward" -> a.move(a.center().add(n.scale(action.equals("back") ? -step : step)),0);
            case "rollminus", "rollplus" -> a.roll(Math.toDegrees(angle),0);
            case "yawminus", "yawplus" -> a.place(a.center(), n.scale(c).add(x.scale(s)), u, 0);
            case "pitchminus", "pitchplus" -> a.place(a.center(), n.scale(c).subtract(u.scale(s)), u.scale(c).add(n.scale(s)),0);
            case "flip" -> a.place(a.center(), n.scale(-1), u,0);
        }
    }

    @Override public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!selected || !(entity instanceof ServerPlayer p) || p.tickCount%5 != 0) return;
        Draft d = EDITORS.get(p.getUUID());
        if (d == null || d.level != level) return;
        if (d.first != null) mark(p,d.first);
        if (d.second != null) mark(p,d.second);
        if (d.entrance != null) {
            Plane a = d.entrance;
            Vec3 x = a.up.cross(a.normal).scale(a.width*.5), y = a.up.scale(a.height*.5);
            mark(p,a.center.add(x).add(y));
            mark(p,a.center.add(x).subtract(y));
            mark(p,a.center.subtract(x).add(y));
            mark(p,a.center.subtract(x).subtract(y));
        }
        if (d.selected != null && d.selected.open() && d.first == null && d.entrance == null)
            mark(p,d.selected.center().add(d.selected.normal().scale(.15)));
    }

    private static void mark(ServerPlayer p, Vec3 v) {
        if (p.position().distanceToSqr(v)<1024)
            p.serverLevel().sendParticles(p, ParticleTypes.END_ROD,false,v.x,v.y,v.z,1,0,0,0,0);
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) { EDITORS.clear(); }
}
