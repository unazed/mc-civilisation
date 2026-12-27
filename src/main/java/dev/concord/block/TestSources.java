package dev.concord.block;

import dev.concord.network.SourcePayload;
import dev.concord.network.SourceViewPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/** The creative sources', sinks' and heat source's screen: what's set, what it's doing, and changes to it. */
public final class TestSources {
    /** What the screen can set: a liquid's flow (kg/s), a gas's, a liquid's pressure (Pa), a gas's, °C, the heat source's power (W). */
    public static final double MAX_LIQUID_FLOW = 100, MAX_GAS_FLOW = 1, MAX_LIQUID_PA = 1_000_000, MAX_GAS_PA = 5000,
            MIN_C = -50, MAX_LIQUID_C = 99, MAX_GAS_C = 1500, MAX_STEAM_C = 400, STEAM_C = 170;
    private static final List<String> GASES = List.of("flue", "air");

    private TestSources() {
    }

    private static boolean steam(String fluid) {
        return dev.concord.sim.flows.Fluid.STEAM.name().equals(fluid);
    }

    public static void sendView(ServerPlayer player, ServerLevel level, BlockPos pos) {
        var be = level.getBlockEntity(pos);
        if (be instanceof FeedBlockEntity f) {
            FeedBlock.Kind k = f.kind();
            double[] now = k.liquid ? dev.concord.liquid.Liquids.feedReading(level, pos) : dev.concord.heat.Flues.feedReading(level, pos);
            List<SourceViewPayload.Carried> carried = new java.util.ArrayList<>();
            if (k.source) for (String c : f.carries()) carried.add(new SourceViewPayload.Carried(c, (float) f.carried(c)));
            PacketDistributor.sendToPlayer(player, new SourceViewPayload(pos, k.ordinal(), f.fluid(),
                    k.liquid ? dev.concord.liquid.Fluids.piped() : GASES, false, f.rate(), f.pascals(), f.celsius(),
                    now == null ? 0 : (float) now[0], now == null ? 0 : (float) now[1], carried));
        } else if (be instanceof HeatSourceBlockEntity h) {
            PacketDistributor.sendToPlayer(player, new SourceViewPayload(pos, SourceViewPayload.HEAT, "", List.of(), h.thermostat(),
                    h.watts(), 0, h.celsius(), (float) h.giving(), (float) ((h.thermostat() && dev.concord.heat.Heat.indoors(level, pos) ? dev.concord.heat.Heat.roomTemperature(level, pos) : h.temperature()) - 273.15), List.of()));
        }
    }

    public static void act(ServerPlayer player, SourcePayload p) {
        if (!(player.level() instanceof ServerLevel level) || player.distanceToSqr(p.pos().getCenter()) > 16 * 16) return;
        var be = level.getBlockEntity(p.pos());
        if (be instanceof FeedBlockEntity f && p.field().equals("carry")) {
            if (!f.kind().source || !f.carries().contains(p.text())) return;
            f.carry(p.text(), Double.isFinite(p.value()) ? p.value() : 0);
        } else if (be instanceof FeedBlockEntity f) {
            boolean liquid = f.kind().liquid;
            String fluid = f.fluid();
            double rate = f.rate(), pa = f.pascals(), c = f.celsius();
            switch (p.field()) {
                case "fluid" -> {
                    if (!(liquid ? dev.concord.liquid.Fluids.piped() : GASES).contains(p.text())) return;
                    fluid = p.text();
                    // Steam set colder than it boils would only condense in the pipes: start it hot.
                    if (steam(fluid) && c < 100) c = STEAM_C;
                    if (liquid && !steam(fluid)) c = Math.min(c, MAX_LIQUID_C);
                }
                case "rate" -> rate = clamp(p.value(), 0, liquid ? MAX_LIQUID_FLOW : MAX_GAS_FLOW);
                case "pressure" -> pa = clamp(p.value(), 0, liquid ? MAX_LIQUID_PA : MAX_GAS_PA);
                case "celsius" -> c = clamp(p.value(), MIN_C, !liquid ? MAX_GAS_C : steam(fluid) ? MAX_STEAM_C : MAX_LIQUID_C);
                default -> {
                    return;
                }
            }
            f.set(fluid, rate, pa, c);
        } else if (be instanceof HeatSourceBlockEntity h) {
            boolean thermostat = h.thermostat();
            double w = h.watts(), c = h.celsius();
            switch (p.field()) {
                case "mode" -> thermostat = !thermostat;
                case "rate" -> w = clamp(p.value(), -HeatSourceBlockEntity.MOST, HeatSourceBlockEntity.MOST);
                case "celsius" -> c = clamp(p.value(), MIN_C, MAX_GAS_C);
                default -> {
                    return;
                }
            }
            h.set(thermostat, w, c);
        } else {
            return;
        }
        sendView(player, level, p.pos());
    }

    private static double clamp(double v, double lo, double hi) {
        return Double.isFinite(v) ? Math.max(lo, Math.min(hi, v)) : lo;
    }
}
