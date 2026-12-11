package dev.concord.steam;

import dev.concord.heat.Heat;
import dev.concord.network.HeatReadingPayload;
import dev.concord.sim.flows.Boiler;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/** A boiler's screen, sent as a reading (HeatReadingPayload.BOILER) and refreshed every second. */
public final class BoilerView {
    private BoilerView() {
    }

    public static void send(ServerPlayer player, ServerLevel level, BlockPos pos, boolean open) {
        if (!(level.getBlockEntity(pos) instanceof BoilerBlockEntity b)) return;
        Boiler.Drum d = b.drum();
        List<String> problems = new ArrayList<>();
        if (b.shape() != null) problems.addAll(b.shape().problems());
        if (b.formed() && b.heatTaken() <= 0) {
            // None against its shell, or there are and none is lit (a lit one still colder than the water is only warming up).
            int fires = 0, lit = 0;
            for (long c : b.shape().shell()) {
                BlockPos p = BlockPos.of(c);
                for (net.minecraft.core.Direction side : net.minecraft.core.Direction.values()) {
                    if (level.getBlockEntity(p.relative(side)) instanceof dev.concord.block.FireboxBlockEntity f) {
                        fires++;
                        if (f.lit()) lit++;
                    }
                }
            }
            if (fires == 0) problems.add("no_fire");
            else if (lit == 0) problems.add("fires_out");
        }
        if (b.formed() && !b.plugged()) problems.add("no_plug");
        if (b.formed() && d.water() < b.crownWater() && b.crown() > 0) problems.add("low_water");
        if (b.formed() && Boiler.scale(d.fouling()) < 1) problems.add("scaled");
        double setting = 0;
        if (b.shape() != null) {
            for (long c : b.shape().safety()) {
                var s = level.getBlockState(BlockPos.of(c));
                if (s.getBlock() instanceof SafetyValveBlock) setting = setting == 0 ? SafetyValveBlock.setting(s) : Math.min(setting, SafetyValveBlock.setting(s));
            }
        }
        List<Float> nums = new ArrayList<>(List.of((float) d.water(), (float) b.crownWater(), (float) (d.room * Boiler.WATER_DENSITY),
                (float) (d.gauge() / 1000), (float) (d.kelvin() - Boiler.ZERO), (float) (setting / 1000), (float) (b.heatTaken() / 1000),
                (float) (b.steamOut() * 3600), (float) (b.fedRate() * 3600), (float) (b.vented() * 3600),
                (float) (b.shape() == null ? 0 : b.shape().inside().size()), b.plugged() ? 1f : 0f, b.formed() ? 1f : 0f));
        // 13 on: what its water carries (% of it), in the order water's carried things are.
        int carries = dev.concord.sim.flows.Fluid.WATER.carries().size();
        for (int i = 0; i < carries; i++) {
            nums.add(i < d.carried.length && d.water() > 1e-6 ? (float) (100 * d.carried[i] / (d.water() + d.solids())) : 0f);
        }
        float[][] h = b.history();
        List<HeatReadingPayload.Series> series = new ArrayList<>();
        series.add(Heat.line("boiler_pressure", 0xFFE8742A, "kPa", h[0], h[2]));
        series.add(Heat.line("boiler_steam", 0xFFDDDDDD, "kg/h", h[0], h[3]));
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new HeatReadingPayload(pos, String.join("|", problems), HeatReadingPayload.BOILER, nums, series, open));
    }
}
