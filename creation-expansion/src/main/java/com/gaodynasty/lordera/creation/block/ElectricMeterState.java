package com.gaodynasty.lordera.creation.block;

import com.gaodynasty.gdynworld.api.script.client.ClientDelta;
import net.minecraft.core.BlockPos;

public final class ElectricMeterState {
    public record MeterReading(double voltage, double current, double power, double energyKJ) {}
    private static final String TABLE="lordera_creation:meter_reading";
    private ElectricMeterState() {}

    public static MeterReading at(BlockPos pos) {
        float volts=ClientDelta.get(TABLE,pos,0,Float.NaN);
        if (!Float.isFinite(volts)) return null;
        return new MeterReading(volts,ClientDelta.get(TABLE,pos,1,0),
                ClientDelta.get(TABLE,pos,2,0),ClientDelta.get(TABLE,pos,3,0));
    }
}
