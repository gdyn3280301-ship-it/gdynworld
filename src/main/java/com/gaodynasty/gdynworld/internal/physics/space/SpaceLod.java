package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.ServerLoad;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import net.minecraft.server.level.ServerLevel;

/** Conservative eligibility shared by environmental sampling and opt-in tickers. */
public final class SpaceLod {
    private SpaceLod() {}

    public static int period() {
        return ServerLoad.atLeast(ServerLoad.Level.BUSY) ? 4 : 2;
    }

    public static boolean remote(ServerLevel level, BodyBase body) {
        if (!body.asleep() && !body.still()) return false;
        var players=level.players();
        if (players.isEmpty() || players.size()>32) return false;
        double range=body.radius()+96;
        var at=body.position();
        for (var p:players) if (p.distanceToSqr(at)<=range*range || Seats.of(p)==body) return false;
        return true;
    }
}
