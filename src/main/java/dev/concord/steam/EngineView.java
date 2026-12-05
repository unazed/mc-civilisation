package dev.concord.steam;

import dev.concord.heat.Heat;
import dev.concord.network.HeatReadingPayload;
import dev.concord.sim.kinetics.EngineShape;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/** An engine's screen, sent as a reading (HeatReadingPayload.ENGINE) and refreshed every second. */
public final class EngineView {
    private EngineView() {
    }

    public static void send(ServerPlayer player, ServerLevel level, BlockPos pos, boolean open) {
        Engines.Engine e = Engines.at(level, pos);
        List<String> problems = new ArrayList<>();
        List<Float> nums = new ArrayList<>();
        List<HeatReadingPayload.Series> series = new ArrayList<>();
        BlockPos at = pos;
        if (e == null) {
            problems.add("no_cylinder");
            for (int i = 0; i < 11; i++) nums.add(0f);
        } else {
            at = e.lead;
            EngineShape.Found f = e.shape;
            problems.addAll(f.problems());
            boolean fed = false, choked = false;
            for (EngineShape.Cylinder c : f.cylinders()) {
                if (level.getBlockEntity(Engines.pos(c.cell())) instanceof CylinderBlockEntity cy && cy.fed(level.getGameTime())) {
                    fed = true;
                    // Its exhaust held at half what comes in, or more: shut in, or piped somewhere that won't take it.
                    if (cy.gauge() > 50e3 && cy.back() > 0.5 * cy.gauge()) choked = true;
                }
            }
            if (f.formed() && !fed) problems.add(0, "no_steam");
            if (choked) problems.add(0, "exhaust_choked");
            double cutoff = -1;
            for (EngineShape.Cylinder c : f.cylinders()) {
                double here = CylinderBlock.cutoff(level.getBlockState(Engines.pos(c.cell())));
                cutoff = cutoff < 0 ? here : Math.abs(cutoff - here) < 1e-6 ? cutoff : -2;
            }
            double rate = e.kw > 0.05 ? e.steam * 3600 / e.kw : 0;
            nums.addAll(List.of((float) e.rpm, (float) e.governed(level), (float) e.kw, (float) e.torque, (float) (e.gauge / 1000),
                    (float) (e.steam * 3600), (float) cutoff, (float) rate, (float) f.cylinders().size(), f.flywheel() != null ? 1f : 0f,
                    f.formed() ? 1f : 0f));
            for (int i = 0; i < f.cylinders().size(); i++) {
                EngineShape.Cylinder c = f.cylinders().get(i);
                nums.add(c.size() == dev.concord.sim.kinetics.SteamEngine.Size.LARGE ? 1f : 0f);
                nums.add((float) (i < e.cylTorque.length ? e.cylTorque[i] : 0));
                nums.add((float) (i < e.cylSteam.length ? e.cylSteam[i] * 3600 : 0));
                nums.add((float) CylinderBlock.cutoff(level.getBlockState(Engines.pos(c.cell()))));
            }
            float[][] h = e.history();
            series.add(Heat.line("engine_rpm", 0xFF7FB2FF, "rpm", h[0], h[1]));
            series.add(Heat.line("engine_power", 0xFFE8742A, "kW", h[0], h[2]));
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new HeatReadingPayload(at, String.join("|", problems), HeatReadingPayload.ENGINE, nums, series, open));
    }
}
