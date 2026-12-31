package creation.industry;

import com.gaodynasty.gdynworld.api.script.DeltaSync;
import com.gaodynasty.gdynworld.api.script.PerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import java.util.Map;

/** Fixed world positions only. Values are volts, amps, watts and optionally kJ. */
public final class MachineTelemetry implements AutoCloseable {
    private final Map<ServerLevel,DeltaSync> tables=PerLevel.map();
    private final String channel;
    private final float[] row;

    public MachineTelemetry(String channel,int width) {
        this.channel=channel;
        this.row=new float[width];
    }
    public void publish(ServerLevel level,BlockPos pos,double v,double a,double w,double kj) {
        if (level.getServer().getLevel(level.dimension())!=level) return;
        row[0]=(float)v;
        row[1]=(float)a;
        row[2]=(float)w;
        if (row.length==4) row[3]=(float)kj;
        tables.computeIfAbsent(level,l -> new DeltaSync(l,channel,row.length)).put(pos,row);
    }
    public void remove(ServerLevel level,BlockPos pos) {
        DeltaSync table=tables.get(level);
        if (table!=null) table.remove(pos);
    }
    @Override public void close() {
        tables.values().forEach(DeltaSync::close);
        tables.clear();
    }
}
