package dev.concord.block;

import dev.concord.sim.flows.Parcel;
import dev.concord.ConcordRegistry;
import dev.concord.heat.Heat;
import dev.concord.heat.HeatBody;
import dev.concord.heat.Readings;
import dev.concord.sim.flows.PipeFlood;
import dev.concord.settlement.TarStills;
import dev.concord.sim.TarStill;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Feed;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;

/**
 * A tar still's pot as a heat body (sim/TarStill): held at its charge's temperature while what heats
 * it (a firebox under it by contact, a heating wall under it through give) and what it loses are told
 * to it, and each second that heat warms its charge or boils its oils off. What comes over goes through
 * its worm into the receiver its run-off is turned to; past the last cut what's left is pitch, drawn
 * hot into its pitch bay. Run by itself or by its stillman (settlement/TarStills). In the pipes, a sink
 * of tar on its sides and top while it's charging.
 */
public class TarStillBlockEntity extends BlockEntity implements HeatBody, dev.concord.liquid.PipeFeed, dev.concord.liquid.FluidPort {
    /** Tar it takes in at most (kg/s). */
    public static final double CHARGES = 0.5;
    /** Run by itself, a run starts with no less than this in it (kg) once the tar stops coming; worked, its stillman shuts the cock on whatever came. */
    public static final double LEAST = 30;
    /** Tar coming slower than this (kg/s) has stopped, as far as charging goes: a condenser's tar tap only trickles. */
    public static final double TRICKLE = 0.05;
    /** W/K it loses to the air: a lagged pot. */
    private static final double LOSS = 10;

    private final TarStill.Batch batch = new TarStill.Batch();
    /** The receiver its run-off is turned to (a cut, 0 to 3). */
    private int runoff;
    /** Its charging cock open; seconds since tar last came while it was. */
    private boolean charging;
    private int dry;
    /** Tar run in since last second (a parcel: as warm as it came); heat given by a heating wall since last second (W); what Heat told it came and went. */
    private Parcel tarIn = Parcel.none("tar");
    private double given, took, lost;
    /** Last second's cooling water as it came in (K). */
    private double waterIn = 288.15;
    /** Last second's: heat in (W), what came over (kg/s), condensed (kg/s), lost as vapour (kg/s), spilt with nowhere to go (kg/s), cooling water (kg/s), its outlet (K). */
    private double heat, came, condensed, vapourLost, spilt, water, waterOut = 288.15;
    private final Readings readings = new Readings(3);

    public TarStillBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.TAR_STILL_ENTITY.get(), pos, state);
    }

    // ---- what it's doing ----

    public TarStill.Batch batch() {
        return batch;
    }

    public int runoff() {
        return runoff;
    }

    public boolean charging() {
        return charging;
    }

    /** Whether its run's at its end: what's left is pitch to draw. */
    public boolean ended(double endC) {
        return batch.charge > 0 && !charging && TarStill.boils(batch.over / batch.charge) >= endC - 0.5;
    }

    /**
     * Whether what's under it should burn: it has a charge still to run; or its run's over and its pitch
     * has gone too cold to draw (PITCH_RUNS) with a bay to draw it into, warmed till it runs again.
     */
    public boolean wantsHeat() {
        if (batch.charge <= 0 || charging) return false;
        double[] cuts = level instanceof ServerLevel sl ? TarStills.cuts(sl, worldPosition) : TarStill.DEFAULT_CUTS;
        if (!ended(cuts[cuts.length - 1])) return true;
        return batch.kelvin < TarStill.PITCH_RUNS + REWARMS && level instanceof ServerLevel sl
                && TarStills.seen(sl, worldPosition).bays().stream().anyMatch(b -> b.room() >= 1);
    }

    /** How far over where its pitch runs a pot of set pitch is warmed (K), so it's drawn before it sets again. */
    private static final double REWARMS = 25;

    public double heat() {
        return heat;
    }

    public double came() {
        return came;
    }

    public double condensed() {
        return condensed;
    }

    public double vapourLost() {
        return vapourLost;
    }

    public double spilt() {
        return spilt;
    }

    public double water() {
        return water;
    }

    public double waterOut() {
        return waterOut;
    }

    /** Its charging cock opened (it takes tar until it's full, or the tar stops with enough in it) or shut. */
    public void charge(boolean open) {
        charging = open;
        dry = 0;
        setChanged();
    }

    /** Its run-off turned to a cut's receiver. */
    public void turn(int cut) {
        runoff = Math.max(0, Math.min(TarStill.CUTS.size() - 1, cut));
        setChanged();
    }

    /** Heat given it by a heating wall under it this second (W). */
    public void give(double watts) {
        given += watts;
    }

    /** After a network's step: the tar piped in this tick. */
    public void fedTar(Parcel tar) {
        tarIn = tarIn.plus(tar);
    }

    public double waterIn() {
        return waterIn;
    }

    /** Tar it'll take this tick at most (kg/s): while charging, as far as there's room. */
    public double takesTar() {
        return charging ? Math.min(CHARGES, Math.max(0, TarStill.POT - batch.charge) / 0.05) : 0;
    }

    /** Pitch drawn into its bays (hot enough to run): true if it all went, and the pot's empty for its next charge. */
    public boolean draw(java.util.List<PitchBayBlockEntity> bays) {
        if (batch.charge <= 0 || batch.kelvin < TarStill.PITCH_RUNS) return false;
        double before = batch.left(), left = before;
        for (PitchBayBlockEntity b : bays) left -= b.fill(left, batch.kelvin);
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {
            double went = before - Math.max(0, left);
            dev.concord.settlement.Economy.madeAt(sl, worldPosition, dev.concord.settlement.TarStills.PITCH, went, went);
        }
        if (left > 0.5) {
            // Some went: what's left stays, a smaller pot of pitch.
            batch.over = batch.charge - left;
            setChanged();
            return false;
        }
        double k = batch.kelvin;
        batch.empty();
        batch.kelvin = k;
        runoff = 0;
        setChanged();
        return true;
    }

    // ---- as a heat body ----

    @Override
    public double temperature() {
        return batch.kelvin;
    }

    @Override
    public void temperature(double kelvin) {
        batch.kelvin = kelvin;
    }

    @Override
    public double capacity() {
        return batch.capacity();
    }

    @Override
    public double loss() {
        return LOSS;
    }

    @Override
    public double heatIn() {
        return 0;
    }

    @Override
    public boolean held() {
        return true;
    }

    @Override
    public void took(Map<BlockPos, Double> byCell, double lost) {
        double in = 0;
        for (double w : byCell.values()) in += w;
        took = in;
        this.lost = lost;
    }

    @Override
    public void heated(double seconds) {
        if (!(level instanceof ServerLevel sl)) return;
        TarStills.Seen seen = TarStills.seen(sl, worldPosition);
        double[] cuts = TarStills.cuts(sl, worldPosition);
        double endC = cuts[cuts.length - 1];
        boolean auto = TarStills.automatic(sl, worldPosition);
        double ambient = Heat.ambient(sl, worldPosition);
        // Tar run in, as warm as it came.
        if (tarIn.kg() > 0) batch.charge(tarIn.kg(), tarIn.kelvin());
        if (charging) {
            dry = tarIn.kg() > TRICKLE * seconds ? 0 : dry + 1;
            if (batch.charge >= TarStill.POT - 0.5 || (dry >= 10 && batch.charge >= (auto ? LEAST : 1e-3))) charging = false;
        }
        tarIn = Parcel.none("tar");
        heat = took - lost + given;
        given = 0;
        double kg = TarStill.step(batch, heat, seconds, endC);
        came = kg / seconds;
        double head = batch.head();
        // Run by itself, its run-off follows the head's thermometer; its stillman turns it by hand.
        int cut = Double.isNaN(head) ? 0 : Math.min(TarStill.CUTS.size() - 1, TarStill.cut(head, cuts));
        if (auto) runoff = cut;
        // Through its worm: the water that ran through the worms since last second, as warm as it came in.
        Parcel w = Parcel.of("water", 0, ambient);
        double[] each = new double[seen.worms().size()];
        for (int i = 0; i < each.length; i++) {
            Parcel through = seen.worms().get(i).take();
            each[i] = through.kg();
            w = w.plus(through);
        }
        water = w.kg() / seconds;
        waterIn = w.kg() > 0 ? w.kelvin() : ambient;
        TarStill.Worm out = TarStill.worm(came, Double.isNaN(head) ? 15 : head, water, waterIn);
        // The heat it took goes into the water leaving each worm, by what ran through it.
        for (int i = 0; i < each.length; i++) seen.worms().get(i).heat(w.kg() > 0 ? out.watts() * each[i] / w.kg() : 0);
        condensed = out.condensed();
        vapourLost = out.lost();
        waterOut = out.waterOut();
        boolean distilling = batch.charge > 0 && !ended(endC) && batch.kelvin > 343.15; // from a little under where it first boils, the water there before the vapour
        for (StillWormBlockEntity worm : seen.worms()) worm.want(distilling ? StillWormBlockEntity.MOST / seen.worms().size() : 0);
        // Into the receiver it's turned to; with none, or it full, it runs on the ground.
        double run = condensed * seconds;
        double caught = 0;
        for (StillReceiverBlockEntity r : seen.receivers()) {
            if (run <= 1e-9) break;
            if (r.fluid().equals(TarStill.CUTS.get(runoff))) {
                double got = r.fill(run, TarStill.DISTILLATE_OUT);
                run -= got;
                caught += got;
            }
        }
        // For the labour books, by mass: what's caught (spilt is lost).
        dev.concord.settlement.Economy.madeAt(sl, worldPosition, dev.concord.settlement.Economy.fluid(TarStill.CUTS.get(runoff)), caught, caught);
        spilt = run / seconds;
        for (PitchBayBlockEntity b : seen.bays()) b.cool(ambient);
        // Run by itself: its pitch drawn as soon as its run's over, and charged again once it's empty.
        if (auto) {
            if (ended(endC)) draw(seen.bays());
            if (batch.charge <= 0 && !charging) charge(true);
        }
        readings.add(sl.getGameTime() / 1000.0, batch.kelvin - 273.15, Double.isNaN(head) || came <= 0 ? Double.NaN : head, condensed * 3600 / 1.03);
        setChanged();
    }

    @Override
    public float[][] history() {
        return readings.snapshot();
    }

    // ---- in the pipes ----

    @Override
    public PipeFlood.At at() {
        return PipeFlood.At.feed(dev.concord.sim.flows.Fluid.TAR.name(), Cells.ALL & ~(1 << Direction.DOWN.ordinal()));
    }

    @Override
    public Feed feed() {
        return new Feed(false, CHARGES, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) {
            Heat.add(level, worldPosition);
            dev.concord.liquid.Liquids.add(level, worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) {
            Heat.remove(level, worldPosition);
            dev.concord.liquid.Liquids.remove(level, worldPosition);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("charge", batch.charge);
        tag.putDouble("over", batch.over);
        tag.putDouble("kelvin", batch.kelvin);
        tag.putInt("runoff", runoff);
        tag.putBoolean("charging", charging);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        batch.charge = tag.getDouble("charge");
        batch.over = tag.getDouble("over");
        batch.kelvin = tag.contains("kelvin") ? tag.getDouble("kelvin") : 288.15;
        runoff = tag.getInt("runoff");
        charging = tag.getBoolean("charging");
    }

    /** Its pot takes tar while its charging cock's open. */
    @Override
    public Take takes(String fluid, java.util.function.Supplier<Parcel> line) {
        return Take.of(dev.concord.sim.flows.Fluid.TAR.name().equals(fluid) ? takesTar() : 0);
    }

    @Override
    public void took(Parcel tar) {
        if (!tar.empty() && dev.concord.sim.flows.Fluid.TAR.name().equals(tar.fluid())) fedTar(tar);
    }
}
