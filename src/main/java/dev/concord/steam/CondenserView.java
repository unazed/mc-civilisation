package dev.concord.steam;

import dev.concord.heat.Heat;
import dev.concord.network.HeatReadingPayload;
import dev.concord.sim.flows.Condenser;
import dev.concord.sim.flows.CondenserShape;
import dev.concord.sim.flows.Fluid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/** A condenser's screen, sent as a reading (HeatReadingPayload.CONDENSER) and refreshed every second. */
public final class CondenserView {
    private CondenserView() {
    }

    public static void send(ServerPlayer player, ServerLevel level, BlockPos pos, boolean open) {
        Condensers.Unit u = Condensers.at(level, pos);
        List<String> problems = new ArrayList<>();
        List<Float> nums = new ArrayList<>();
        List<HeatReadingPayload.Series> series = new ArrayList<>();
        BlockPos at = pos;
        if (u == null) {
            problems.add("no_shell");
            for (int i = 0; i < 12; i++) nums.add(0f);
        } else {
            at = u.lead;
            CondenserShape.Found f = u.shape;
            Condenser.State s = u.state;
            for (String p : f.problems()) if (CondenserShape.fatal(p)) problems.add(p);
            if (Condenser.flooded(u.shells(), u.hotwells(), s.water) > 0) problems.add("flooding");
            if (u.vented > 1e-5) problems.add("venting");
            if (f.formed() && u.water < 0.01) problems.add("no_cooling");
            for (String p : f.problems()) if (!CondenserShape.fatal(p)) problems.add(p);
            nums.addAll(List.of((float) ((Fluid.ATMOSPHERE - s.pascals) / 1000), (float) (u.steam * 3600), (float) (u.condensed * 3600),
                    (float) (u.vented * 3600), (float) (s.kelvin - 273.15), (float) (u.waterIn - 273.15), (float) (u.waterOut - 273.15),
                    (float) u.water, (float) s.water, (float) (Condenser.HOTWELL * u.hotwells()), (float) u.shells(), f.formed() ? 1f : 0f));
            float[][] h = u.history();
            series.add(Heat.line("condenser_vacuum", 0xFF7FB2FF, "kPa", h[0], h[1]));
            series.add(Heat.line("condenser_condensed", 0xFFE8742A, "kg/h", h[0], h[2]));
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new HeatReadingPayload(at, String.join("|", problems), HeatReadingPayload.CONDENSER, nums, series, open));
    }
}
