package dev.concord.liquid;

import dev.concord.sim.flows.Parcel;
import dev.concord.block.GasholderBlock;
import dev.concord.block.GasholderBlockEntity;
import dev.concord.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Gasholders (the owner's ask, 2026-12-11): the gasholder blocks set against each other are one
 * holder, as a real one's bell floating in its tank: it holds its gas at one steady pressure however
 * full it is, so it takes gas while the main's over that and gives it back while it's under. Its
 * blocks are remembered until one's set down, taken away, loaded or unloaded.
 */
public final class Gasholders {
    private Gasholders() {
    }

    /**
     * What a block holds (kg): softened, some 2.5 times what a cubic metre of coal gas weighs, so a
     * holder three blocks each way takes a 144-coal charge's gas.
     */
    public static final double KG = 1.2;
    /** What it holds its gas at (Pa over the outside): a bell's weight, under an offtake's bleeder. */
    public static final double PRESSURE = 1500;
    /** The most one of its blocks passes, in or out (kg/s). */
    public static final double MOST = 0.2;
    /** How far past its pressure the main goes before it turns (Pa), and how long nothing's moved first (ticks). */
    static final double BAND = 100;
    /** How long its gas takes to come to the air's temperature (s, to within 1/e). */
    static final double COOLS = 600;
    static final int IDLE = 20;
    /** The most blocks one holder is. */
    private static final int LARGEST = 256;

    /** A holder: its blocks, and what's gone in and out of late. */
    public static final class Holder {
        final List<GasholderBlockEntity> blocks;
        /** This tick's flow in and out (kg/s), the main's pressure at it (Pa), and the ticks nothing's moved. */
        double flowIn, flowOut, main = Double.NaN;
        int idle;
        long ticked = Long.MIN_VALUE;
        private double in, out;
        private final dev.concord.sim.Mean meanIn = new dev.concord.sim.Mean(), meanOut = new dev.concord.sim.Mean();

        Holder(List<GasholderBlockEntity> blocks) {
            this.blocks = blocks;
        }

        public double kg() {
            double kg = 0;
            for (GasholderBlockEntity b : blocks) kg += b.kg();
            return kg;
        }

        public double holds() {
            return KG * blocks.size();
        }

        /** Over the last second, in and out (kg/s). */
        public double in() {
            return in;
        }

        public double out() {
            return out;
        }

        public boolean giving() {
            return !blocks.isEmpty() && blocks.get(0).giving();
        }

        /** What it holds, as one parcel: its blocks' mixed. */
        public Parcel held() {
            Parcel all = Parcel.none(dev.concord.sim.flows.Fluid.COAL_GAS.name());
            for (GasholderBlockEntity b : blocks) all = all.plus(b.lot());
            return all;
        }

        /** A parcel into it (what there's room for), mixed with what it has. */
        void put(Parcel in) {
            if (in.kg() > 0) hold(held().plus(in.part(holds() - kg())));
        }

        /** So much taken out of it: the parcel that left. */
        Parcel take(double kg) {
            Parcel all = held(), out = all.part(kg);
            if (out.kg() > 0) hold(all.less(out.kg()));
            return out;
        }

        /** Holds this, spread evenly; its gauge strips follow. */
        private void hold(Parcel all) {
            if (blocks.isEmpty()) return;
            double each = all.kg() / blocks.size();
            int level = (int) Math.round(4 * each / KG);
            for (GasholderBlockEntity b : blocks) {
                b.lot(all.weighing(each));
                var st = b.getBlockState();
                if (b.getLevel() != null && st.hasProperty(GasholderBlock.LEVEL) && st.getValue(GasholderBlock.LEVEL) != level) {
                    b.getLevel().setBlock(b.getBlockPos(), st.setValue(GasholderBlock.LEVEL, level), 2);
                }
            }
        }

        /** A tick's end: its flows kept for its readout; turned if the main's gone past it with nothing moving. */
        void ticked() {
            meanIn.add(flowIn);
            meanOut.add(flowOut);
            if (meanIn.count() >= 20) {
                // Under its bell the gas cools to the air's, as a machine's water does (what it carries stays in it).
                Parcel all = held();
                if (all.kg() > 0 && Math.abs(all.kelvin() - dev.concord.sim.flows.Fluid.AMBIENT) > 0.5) hold(all.stood(dev.concord.sim.flows.Fluid.AMBIENT, 1, COOLS));
                in = meanIn.take();
                out = meanOut.take();
            }
            idle = flowIn + flowOut > 1e-5 ? 0 : idle + 1;
            if (idle >= IDLE && !Double.isNaN(main)) {
                boolean giving = giving();
                double kg = kg();
                if (!giving && main < PRESSURE - BAND && kg > 0.01) turn(true);
                else if (giving && main > PRESSURE + BAND && kg < holds() - 0.01) turn(false);
            }
            flowIn = flowOut = 0;
            main = Double.NaN;
        }

        private void turn(boolean giving) {
            idle = 0;
            for (GasholderBlockEntity b : blocks) b.giving(giving);
        }
    }

    private static final Map<String, Map<Long, Holder>> HOLDERS = new HashMap<>();

    /** The holder a block's part of, or null if there's no gasholder block there. */
    public static Holder of(ServerLevel level, BlockPos pos) {
        Map<Long, Holder> known = HOLDERS.computeIfAbsent(SettlementService.dimensionId(level), k -> new HashMap<>());
        Holder h = known.get(pos.asLong());
        if (h != null) return h;
        if (!(level.getBlockEntity(pos) instanceof GasholderBlockEntity first)) return null;
        List<GasholderBlockEntity> blocks = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        open.add(pos.immutable());
        seen.add(pos.asLong());
        blocks.add(first);
        while (!open.isEmpty() && blocks.size() < LARGEST) {
            BlockPos p = open.poll();
            for (Direction d : Direction.values()) {
                BlockPos q = p.relative(d);
                if (!seen.add(q.asLong()) || !level.isLoaded(q)) continue;
                if (level.getBlockEntity(q) instanceof GasholderBlockEntity b) {
                    blocks.add(b);
                    open.add(q);
                    if (blocks.size() >= LARGEST) break;
                }
            }
        }
        h = new Holder(List.copyOf(blocks));
        // Blocks joined that were turned different ways: as the first is.
        for (GasholderBlockEntity b : blocks) b.giving(first.giving());
        for (GasholderBlockEntity b : blocks) known.put(b.getBlockPos().asLong(), h);
        return h;
    }

    /** A gasholder block set down, taken away, loaded or unloaded: its level's holders are looked at again. */
    public static void touched(Level level) {
        if (level.isClientSide) return;
        HOLDERS.remove(SettlementService.dimensionId(level));
    }

    /** The server's stopped: what's remembered was that world's. */
    public static void clear() {
        HOLDERS.clear();
    }
}
