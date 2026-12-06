package dev.concord.liquid;

import dev.concord.heat.Readings;
import dev.concord.sim.flows.Fluid;
import dev.concord.sim.flows.Shaft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Wells as the liquid networks draw them, each second: what each gave comes out of its chunk's
 * aquifer (liquid/Wells), its own water stands under the water around it by how hard it's drawn
 * (sim/flows/Shaft), wells on one chunk share what its ground gives, and a pipe the water falls past
 * or rises over has its network built again. Also each well head's readings and screen.
 */
public final class WellDraws {
    private WellDraws() {
    }

    /** Each well head's readings (by dimension and cell: m down to the water, drawing L/s, refilling L/s), and what it drew last second (kg/s). */
    private static final Map<String, Readings> WELL_READINGS = new HashMap<>();
    private static final Map<String, Double> DRAWING = new HashMap<>();
    /** How far each well's own water stands under the water around it, drawn as hard as it is (m): coming back up at Shaft.RISE when it's drawn less. */
    private static final Map<String, Double> PULLED = new HashMap<>();
    /** The wells that gave water last second, by dimension and chunk: they share what its ground gives. */
    private static final Map<String, Set<String>> BUSY = new HashMap<>();
    /** What each well drew from each chunk last second (kg/s), by well and chunk. */
    private static final Map<String, Map<Long, Double>> GAVE = new HashMap<>();

    static void clear() {
        WELL_READINGS.clear();
        DRAWING.clear();
        PULLED.clear();
        BUSY.clear();
        GAVE.clear();
    }

    /** One chunk a well draws on now. */
    private record Drawn(ChunkPos chunk, dev.concord.sim.flows.Headings.Part part, int wet) {
    }

    /** The chunks a well draws on now: its own, and those its headings reach under their water. */
    private static List<Drawn> parts(ServerLevel level, BlockPos head) {
        String dim = dev.concord.settlement.SettlementService.dimensionId(level) + "@", me = wellKey(level, head);
        ChunkPos own = new ChunkPos(head);
        List<Drawn> out = new ArrayList<>();
        Wells.Water ow = Wells.water(level, own);
        out.add(new Drawn(own, new dev.concord.sim.flows.Headings.Part(ow.site(), Wells.deficit(level, own), 1,
                Shaft.sharing(BUSY.get(dim + own.toLong()), me), ow.scale()), 0));
        for (var e : Wells.headings(level, head).entrySet()) {
            if (e.getKey() == own.toLong()) continue;
            ChunkPos c = new ChunkPos(e.getKey());
            int wet = dev.concord.sim.flows.Headings.wet(e.getValue(), Wells.level(level, c));
            double contact = dev.concord.sim.flows.Headings.contact(wet);
            if (contact <= 0) continue;
            Wells.Water cw = Wells.water(level, c);
            out.add(new Drawn(c, new dev.concord.sim.flows.Headings.Part(cw.site(), Wells.deficit(level, c), contact,
                    Shaft.sharing(BUSY.get(dim + c.toLong()), me), cw.scale()), wet));
        }
        return out;
    }

    private static List<dev.concord.sim.flows.Headings.Part> of(List<Drawn> parts) {
        List<dev.concord.sim.flows.Headings.Part> out = new ArrayList<>();
        for (Drawn d : parts) out.add(d.part());
        return out;
    }

    private static String wellKey(ServerLevel level, BlockPos head) {
        return dev.concord.settlement.SettlementService.dimensionId(level) + "@" + head.asLong();
    }

    /** Where a well's own water stands (y, m): the water around it, less what it's drawn down by. */
    static double stands(ServerLevel level, BlockPos head) {
        return Wells.level(level, new ChunkPos(head)) - PULLED.getOrDefault(wellKey(level, head), 0.0);
    }

    /**
     * How the ground resists giving a well its water now (Pa a kg/s): its chunk's and those its headings
     * reach, each shared with the other wells drawing on it.
     */
    static double seep(ServerLevel level, BlockPos head, double density) {
        return dev.concord.sim.flows.Headings.seep(of(parts(level, head)), density);
    }

    /**
     * The start of a second, before the networks say what they drew: wells say afresh what they give
     * (one nothing draws from any more gives nothing), and a well's own water comes back up.
     */
    static void second(ServerLevel level) {
        String dim = dev.concord.settlement.SettlementService.dimensionId(level) + "@";
        // Those that gave last second share what their chunk's ground gives this one.
        BUSY.keySet().removeIf(k -> k.startsWith(dim));
        for (var e : DRAWING.entrySet()) {
            if (!e.getKey().startsWith(dim) || e.getValue() < 1e-3) continue;
            // Every chunk it drew from: its own, and those its headings reach.
            for (var c : GAVE.getOrDefault(e.getKey(), Map.of()).entrySet()) {
                if (c.getValue() > 0) BUSY.computeIfAbsent(dim + c.getKey(), k -> new HashSet<>()).add(e.getKey());
            }
        }
        GAVE.keySet().removeIf(k -> k.startsWith(dim) && !DRAWING.containsKey(k));
        DRAWING.keySet().removeIf(k -> k.startsWith(dim));
        // A well's own water comes back up at RISE; one still drawn says below how far down it's held.
        PULLED.entrySet().removeIf(e -> e.getKey().startsWith(dim) && Shaft.rise(e.getValue()) == 0);
        PULLED.replaceAll((k, v) -> k.startsWith(dim) ? Shaft.rise(v) : v);
    }

    /**
     * Once a second: what each well gave comes out of its chunk's aquifer, and its water stands where
     * the aquifer now is. True when a well's own water has fallen past a pipe (the network's to be built again).
     */
    static boolean wells(ServerLevel level, LiquidNet n) {
        boolean moved = false;
        double rho = n.density();
        for (var e : n.wells.entrySet()) {
            Integer node = n.b.well.get(e.getKey());
            if (node == null) continue;
            var chunk = new ChunkPos(e.getValue());
            double kg = n.drawn.getOrDefault(e.getKey(), 0.0);
            n.drawn.put(e.getKey(), 0.0);
            DRAWING.merge(wellKey(level, e.getValue()), Math.max(0, kg), Double::sum);
            // Out of each chunk it reaches, in step with what each gives.
            List<Drawn> parts = parts(level, e.getValue());
            double[] split = dev.concord.sim.flows.Headings.split(of(parts), kg);
            Map<Long, Double> gave = new HashMap<>();
            for (int i = 0; i < parts.size(); i++) {
                Wells.draw(level, parts.get(i).chunk(), split[i]);
                gave.put(parts.get(i).chunk().toLong(), Math.max(0, split[i]));
            }
            GAVE.put(wellKey(level, e.getValue()), gave);
            double lv = Wells.level(level, chunk);
            n.b.net.gauge(node, rho * Fluid.G * (lv - n.wellZ.get(e.getKey())));
            // The well's own water stands under the ground's by what it's drawn: what it gave over the second
            // against how the ground resisted (the second's flow, not the moment's: water rocks in the pipes).
            double pulled = Shaft.pulled(kg, n.seeped.getOrDefault(e.getKey(), 0.0), rho);
            double own = lv - PULLED.merge(wellKey(level, e.getValue()), pulled, Math::max);
            // The ground gives less freely as its store empties, and to each well as more draw on it.
            Integer seep = n.b.seep.get(e.getKey());
            double resists = seep(level, e.getValue(), rho);
            if (seep != null) n.b.net.resistance(seep, resists);
            n.seeped.put(e.getKey(), resists);
            for (long c : n.wet.getOrDefault(e.getKey(), Set.of())) if (Shaft.leaves(BlockPos.getY(c), own)) moved = true;
        }
        return moved;
    }

    /**
     * Once a second, after every well has said how far it's drawn: the networks with a pipe standing dry
     * in a well's shaft that the well's own water has risen over (each to be built again, with the pipe in the water).
     */
    static List<LiquidNet> risen(ServerLevel level, Collection<LiquidNet> nets) {
        List<LiquidNet> out = new ArrayList<>();
        for (LiquidNet n : nets) {
            find:
            for (var e : n.dry.entrySet()) {
                BlockPos head = n.heads.get(e.getKey());
                if (head == null || !level.isLoaded(head)) continue;
                double own = stands(level, head);
                for (long c : e.getValue()) {
                    if (Shaft.reached(BlockPos.getY(c), own)) {
                        out.add(n);
                        break find;
                    }
                }
            }
        }
        return out;
    }

    /** Once a second, every well head loaded: where its water stands, what it gives and what comes back. */
    static void record(ServerLevel level, Collection<BlockPos> anchors) {
        double hours = level.getGameTime() / 1000.0;
        for (BlockPos a : anchors) {
            if (!level.isLoaded(a) || !(level.getBlockEntity(a) instanceof dev.concord.block.WellBlockEntity)) continue;
            double[] w = well(level, a);
            WELL_READINGS.computeIfAbsent(wellKey(level, a), k -> new Readings(3)).add(hours, w[0], w[4], w[2]);
        }
    }

    /**
     * A well's numbers now: m down to the water, m the ground's water is drawn down (as a real well's,
     * of Aquifer.DRAWDOWN), refilling L/s, refilling L/s at most,
     * drawing L/s, m of shaft open, short (1 or 0); its headings: chunks reached past its own (-1
     * without Well Sinking), metres dug; then for each chunk reached, its offset x and z (chunks), wet
     * metres, refilling L/s at most (its share) and what it gave L/s. Refilling is over every chunk
     * reached, by how much of each.
     */
    private static double[] well(ServerLevel level, BlockPos head) {
        var chunk = new ChunkPos(head);
        Wells.Water w = Wells.water(level, chunk);
        double around = Wells.level(level, chunk);
        // Where the water stands in the well itself: under the water around it while it's drawn.
        double lv = around - PULLED.getOrDefault(wellKey(level, head), 0.0);
        int bottom = Wells.bottom(level, head);
        List<Drawn> parts = parts(level, head);
        double refill = 0, most = 0;
        for (Drawn d : parts) {
            double r = d.part().site().recharge() * d.part().contact();
            refill += r * Math.min(1, d.part().deficit() / dev.concord.sim.flows.Aquifer.STORAGE);
            most += r;
        }
        double drawing = DRAWING.getOrDefault(wellKey(level, head), 0.0);
        int metres = 0;
        for (int[] f : Wells.headings(level, head).values()) metres += f.length;
        List<Double> out = new ArrayList<>(List.of(head.getY() - lv, (w.table() - around) * w.scale(), refill, most, drawing, (double) head.getY() - bottom,
                bottom >= around || bottom >= head.getY() ? 1.0 : 0.0, Wells.sinking(level, head) ? parts.size() - 1.0 : -1.0, (double) metres));
        Map<Long, Double> gave = GAVE.getOrDefault(wellKey(level, head), Map.of());
        for (int i = 1; i < parts.size(); i++) {
            Drawn d = parts.get(i);
            out.addAll(List.of((double) d.chunk().x - chunk.x, (double) d.chunk().z - chunk.z, (double) d.wet(),
                    d.part().site().recharge() * d.part().contact(), gave.getOrDefault(d.chunk().toLong(), 0.0)));
        }
        double[] a = new double[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    /** A well head's screen. */
    public static void sendWell(net.minecraft.server.level.ServerPlayer player, ServerLevel level, BlockPos head, boolean open) {
        double[] w = well(level, head);
        List<Float> nums = new ArrayList<>();
        for (double v : w) nums.add((float) v);
        List<dev.concord.network.HeatReadingPayload.Series> series = new ArrayList<>();
        var r = WELL_READINGS.get(wellKey(level, head));
        if (r != null) {
            float[][] h = r.snapshot();
            series.add(LiquidReadouts.line("water", 0xFF7FB4FF, "m", h[0], h[1]));
            series.add(LiquidReadouts.line("drawing", 0xFFE8A06A, "L/s", h[0], h[2]));
            series.add(LiquidReadouts.line("refilling", 0xFFB0E0B0, "L/s", h[0], h[3]));
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new dev.concord.network.HeatReadingPayload(head, "well",
                dev.concord.network.HeatReadingPayload.WELL, nums, series, open));
    }
}
