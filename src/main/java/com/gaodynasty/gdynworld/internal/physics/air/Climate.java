package com.gaodynasty.gdynworld.internal.physics.air;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.internal.physics.damage.DamageStore;
import com.gaodynasty.gdynworld.internal.physics.heat.HeatStore;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * 房间里的温度、气压、氧气，按一整间算，每四分之一秒一步。
 * 气压是相对海平面的：几份空气 ÷ 几格大 ×（绝对温度 ÷ 293）。漏风的房间很快和外面一样。
 */
public final class Climate {
    private Climate() {}

    /** 高空吸人也要知道里外差多少气压。 */
    public static boolean on() {
        return com.gaodynasty.gdynworld.api.physics.PhysicsRule.ROOMS.on() || com.gaodynasty.gdynworld.api.physics.PhysicsRule.SUCTION.on();
    }

    /** 方块挨着的那一间。 */
    public static final class Air {
        private final PieceAir of;
        private final int r;

        private Air(PieceAir of, int r) {
            this.of = of;
            this.r = r;
        }

        public double temperature() {
            return of.warm[r];
        }

        public double oxygen() {
            return of.oxygen[r];
        }

        /** 旁边有一格这么热。 */
        public void touch(double t) {
            of.calmClimate=false;
            of.warm[r] += (t - of.warm[r]) * Math.min(0.05, 0.15 / size());
        }

        /** 旁边有一格在烧；缺氧时烧不透，攒下可燃的烟。 */
        public void burn(boolean flames) {
            of.calmClimate=false;
            if (!of.map.rooms.get(r).mouths.isEmpty()) return;
            if (flames) of.oxygen[r] = Math.max(0, of.oxygen[r] - 0.5 / size());
            else of.fuel[r] = Math.min(1, of.fuel[r] + 0.3 / size());
        }

        private double size() {
            return Math.max(1, of.map.rooms.get(r).volume);
        }
    }

    public static @Nullable Air at(Piece p, BlockPos cell) {
        PieceAir a = p.air;
        int r = a.map == null ? -1 : a.map.at(cell.getX(), cell.getY(), cell.getZ());
        return r < 0 ? null : new Air(a, r);
    }

    static double free(PieceAir a, int r) {
        return Math.max(0.2, a.map.rooms.get(r).volume - a.water[r]);
    }

    static double pressure(PieceAir a, int r) {
        return a.air[r] / free(a, r) * (a.warm[r] + 273) / 293;
    }

    public static void step(Piece p, boolean defer) {
        PieceAir a = p.air;
        if (a.map == null || a.water.length == 0) return;
        if (defer && a.calmClimate && !a.busy && a.deferredClimate<3) {
            a.deferredClimate++;
            return;
        }
        int steps=1+a.deferredClimate;
        a.deferredClimate=0;
        a.calmClimate=!a.busy;
        var body=p.body();
        double around=HeatStore.around(body.level(),BlockPos.containing(body.position()));
        double out=Aero.thin(body.level(),body.position().y);
        for (int r = 0; r < a.water.length; r++) {
            var room = a.map.rooms.get(r);
            if (a.water[r]>0 || a.amount[r]>0 || a.fuel[r]>1e-6 || a.oxygen[r]<0.999
                    || Math.abs(around-a.warm[r])>0.5) a.calmClimate=false;
            if (!room.mouths.isEmpty()) {
                double open = 0;
                for (var m : room.mouths) open += m.area();
                double mix = Math.min(0.5, open / room.volume);
                if (steps>1) mix=1-Math.pow(1-mix,steps);
                a.warm[r] += (around - a.warm[r]) * mix;
                a.oxygen[r] += (1 - a.oxygen[r]) * mix;
                a.fuel[r] *= 1 - mix;
                a.air[r] = out * free(a, r) * 293 / (a.warm[r] + 273);
                continue;
            }
            a.warm[r] += (around - a.warm[r]) * (steps==1 ? 0.004 : 1-Math.pow(0.996,steps));
            // 水开了变成气，一格水能变出很多
            if (a.water[r] > 0 && a.warm[r] > 100) {
                double steam = Math.min(a.water[r], (a.warm[r] - 100) * room.volume * 2e-5);
                a.water[r] -= steam;
                if (steam != 0) a.waterChanged();
                a.air[r] += steam * 200;
                a.warm[r] -= (a.warm[r] - 100) * 0.2;
                a.busy = true;
            }
            double over = pressure(a, r) - out;
            if (Math.abs(over)>0.05) a.calmClimate=false;
            if (over > 0.8 && com.gaodynasty.gdynworld.api.physics.PhysicsRule.ROOMS.on()) strain(p, r, room, over);
        }
    }

    /** 一格挡得住几个大气压。 */
    public static double holds(net.minecraft.server.level.ServerLevel level, BlockPos pos, BlockState s) {
        return 0.35 * Math.sqrt(DamageStore.cost(s) * (1 - DamageStore.get(level, pos))) * HeatStore.strength(level, pos, s);
    }

    /** 压在最弱的那格上：快撑不住时慢慢裂，撑不住就炸开。 */
    private static void strain(Piece p, int r, AirMap.Room room, double over) {
        double weakest = Double.POSITIVE_INFINITY;
        BlockPos at = null;
        int skip = Math.max(1, room.cells.length / 3 / 600);
        for (int i = 0; i < room.cells.length; i += 3 * skip) for (Direction d : Direction.values()) {
            BlockPos c = new BlockPos(room.cells[i] + d.getStepX(), room.cells[i + 1] + d.getStepY(), room.cells[i + 2] + d.getStepZ());
            if (p.air.map.at(c.getX(), c.getY(), c.getZ()) == r) continue;
            BlockState s = p.get(c);
            if (s.isAir() || p.air.map.at(c.getX() + d.getStepX(), c.getY() + d.getStepY(), c.getZ() + d.getStepZ()) == r) continue;
            double h = holds(p.level(), p.at(c), s);
            if (h >= weakest) continue;
            weakest = h;
            at = c;
        }
        if (at == null || over < weakest * 0.7) return;
        BlockPos pos = p.at(at);
        if (over < weakest) {
            DamageStore.add(p.level(), pos, 0.02, 0.98, false);
            return;
        }
        var burst = new Bodies.Burst(p.body(), p.world(at), room.volume, over, p.air.warm[r]);
        p.air.air[r] *= Math.max(0, 1 - over / (over + 1));
        DamageStore.add(p.level(), pos, 1, 1, false);
        Bodies.ROOM_BURST.emit(burst);
    }
}
