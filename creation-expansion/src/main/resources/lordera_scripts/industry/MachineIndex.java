package creation.industry;

import core.kit.BlockTracker;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.server.MinecraftServer;
import static creation.industry.ElectricRuntime.*;
import static creation.industry.IndustryRuntime.*;

@Script(defaultOn = true)
public final class MachineIndex extends RuleScript {
    private final BlockTracker blocks = new BlockTracker();

    @Override public void onAttach(MinecraftServer server) {
        blocks.register(ElectricRuntime::track,DYNAMO_ID,MOTOR_ID,CABLE_ID,BATTERY_ID,SWITCH_ID,
                FUSE_ID,TRANSFORMER_ID,LAMP_ID,FURNACE_ID,CREATIVE_POWER_ID,ElectricRuntime.RESISTOR_ID,
                HEATING_COIL_ID,BUZZER_ID,CAPACITOR_ID,INDUCTOR_ID,COOKER_ID,COLD_STORAGE_ID,STROBE_ID,
                RELAY_ID,DIODE_ID,POT_ID,BREAKER_ID,THERMISTOR_ID,PHOTOCELL_ID,TEG_ID,SOLAR_ID,
                ELECTROMAGNET_ID,REDSTONE_BRIDGE_ID);
        blocks.register(ElectricRuntime::ensureBatteryEnergy,BATTERY_ID);
        blocks.register(ElectricMeterScript::track,ElectricMeterScript.METER_ID);
        blocks.register(IndustryRuntime::kiln,KILN_ID);
        blocks.register(IndustryRuntime::boiler,BOILER_ID);
        blocks.register(IndustryRuntime::ensureGenerator,WATER_WHEEL_ID,WIND_ROTOR_ID,ENGINE_ID);
        blocks.register(KineticNetwork::trackSource,KineticNetwork.CREATIVE_MOTOR_ID,
                WATER_WHEEL_ID,WIND_ROTOR_ID,ENGINE_ID,MOTOR_ID);
    }

    @Update(interval = 20)
    public void refresh(MinecraftServer server) { blocks.refresh(server,2); }

    @Override public void onDetach(MinecraftServer server) { blocks.close(); }
}
