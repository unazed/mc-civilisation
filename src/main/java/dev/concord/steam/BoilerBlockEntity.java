package dev.concord.steam;

import dev.concord.ConcordRegistry;
import dev.concord.heat.HeatBody;
import dev.concord.heat.Readings;
import dev.concord.sim.flows.Boiler;
import dev.concord.sim.flows.BoilerShape;
import dev.concord.sim.flows.Cells;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A boiler's front (steam slice 2): the drum (sim/flows/Boiler) and the shell it's found to be
 * (BoilerShape). To Heat it's one body over every block of its shell, held at the drum's temperature:
 * what fires and flues touching it give comes into the water, or onto the crown where the water's
 * gone from a heated plate. Its feed valves fill it and its steam valves draw it through the liquid
 * networks (BoilerPorts). Once a second the drum steps on; past what its plates hold it bursts.
 */
public class BoilerBlockEntity extends BlockEntity implements HeatBody {
    /** W/K each lagged shell face open to the air loses. */
    public static final double LAGGED = 0.5;
    /** The feed valves' float shuts at this share of the drum's height. */
    public static final double WORKING = 0.75;
    /** How often the shape's checked whatever happened (s). */
    private static final int RESHAPE = 10;

    private Boiler.Drum drum = Boiler.Drum.of(1, 1, 0, Boiler.ZERO + 15);
    private boolean plug;
    /** The shell as last found (null until then) and whether it's to be found again. */
    private BoilerShape.Found shape;
    private boolean dirty = true;
    private int sinceShape;
    private final List<BlockPos> cells = new ArrayList<>();
    /** Heated cells: those touching a fire or a flue, kept from Heat's last second; heat each took (W). */
    private Map<BlockPos, Double> took = Map.of();
    /** What it lost through its lagging last second (W), and what flues touching it gave it this second (W). */
    private double lost, flueHeat;
    /** Water fed (kg, and kg·K for its temperature) and steam drawn (kg) since the last second. */
    private double fedKg, fedKgK, drawnKg;
    /** What the water fed since the last second carried that stays in the drum (kg each, as the drum keeps them), and the drum's water its blowdown valves let out since then (kg). */
    private double[] fedCarried = new double[0];
    private double blownKg;
    /** What the feed since the last second carried that boils off (kg each), and what's gone out with the steam drawn since then. */
    private double[] fedVapours = new double[0], drewVapours = new double[0];
    /** The last second's: heat in (W), steam out and vented (kg/s), water fed (kg/s). */
    private double heatIn, steamOut, vented, fedRate;
    private int openFaces;
    private final Readings readings = new Readings(3);

    public BoilerBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.BOILER_ENTITY.get(), pos, state);
    }

    public Boiler.Drum drum() {
        return drum;
    }

    public boolean plugged() {
        return plug;
    }

    public BoilerShape.Found shape() {
        return shape;
    }

    public boolean formed() {
        return shape != null && shape.formed();
    }

    /** Heat it took in last second (W): from fires and flues touching it. */
    public double heatTaken() {
        return heatIn;
    }

    public double steamOut() {
        return steamOut;
    }

    public double vented() {
        return vented;
    }

    public double fedRate() {
        return fedRate;
    }

    /** Fits a fusible plug; false if it has one. */
    public boolean fitPlug() {
        if (plug) return false;
        plug = true;
        setChanged();
        return true;
    }

    /** Something near its shell changed: the shape's found again at the next second. */
    void reshape() {
        dirty = true;
    }

    /** How high its water stands (m over its lowest layer's floor), and how high its shell is (m). */
    public double level() {
        return shape == null ? 0 : Boiler.level(drum.water() / Boiler.WATER_DENSITY, shape.layers());
    }

    public double height() {
        return shape == null ? 1 : shape.layers().length;
    }

    /** Where its feed valves' float shuts (m over its lowest layer's floor). */
    public double working() {
        return height() * WORKING;
    }

    /**
     * Whether its feed valves are open: a float, shut at the working level. It counts the water fed
     * since the drum's last step (once a second): a strong pump overfilled it before the drum caught up.
     */
    public boolean feeding() {
        return formed() && shape != null
                && Boiler.level((drum.water() + fedKg) / Boiler.WATER_DENSITY, shape.layers()) < working();
    }

    /** The pressure at one of its valves (Pa over the outside's): the drum's, and the water over it if it's under the water. */
    public double pressureAt(BlockPos valve) {
        double over = shape == null ? 0 : level() - (valve.getY() + 0.5 - shape.lowest());
        return drum.gauge() + Math.max(0, over) * Boiler.WATER_DENSITY * dev.concord.sim.flows.Fluid.G;
    }

    /**
     * A feed valve took this water this tick: its temperature goes into the drum's heat, and what it
     * carries is kept in the drum's water: what stays there for good (salt, silt), and what boils off
     * (Fluid.boilsOff), which leaves with the steam.
     */
    public void fed(dev.concord.sim.flows.Parcel in) {
        if (in.kg() <= 0) return;
        var carries = dev.concord.sim.flows.Fluid.WATER.carries();
        if (fedCarried.length < carries.size()) fedCarried = java.util.Arrays.copyOf(fedCarried, carries.size());
        if (fedVapours.length < carries.size()) fedVapours = java.util.Arrays.copyOf(fedVapours, carries.size());
        double stays = 0;
        for (int i = 0; i < carries.size(); i++) {
            double kg = in.kg() * in.share(i);
            if (dev.concord.sim.flows.Fluid.WATER.boilsOff(carries.get(i))) fedVapours[i] += kg;
            else fedCarried[i] += kg;
            stays += kg;
        }
        fedKg += in.kg() - stays;
        fedKgK += (in.kg() - stays) * in.kelvin();
    }

    /** Whether a valve in its shell is under its water. */
    public boolean wet(BlockPos valve) {
        if (shape == null) return false;
        double rel = valve.getY() - shape.lowest();
        return rel < 0 ? drum.water() > 0.5 : level() > rel + 0.1;
    }

    /** The drum's water with all it carries, as one parcel under the drum's pressure. */
    public dev.concord.sim.flows.Parcel water() {
        double all = drum.water() + drum.solids() + drum.volatiles();
        double[] sh = new double[dev.concord.sim.flows.Fluid.WATER.shares()];
        for (int i = 0; i < sh.length && all > 1e-9; i++) {
            sh[i] = ((i < drum.carried.length ? drum.carried[i] : 0) + (i < drum.vapours.length ? drum.vapours[i] : 0)) / all;
        }
        return new dev.concord.sim.flows.Parcel("water", all, drum.kelvin(), drum.gauge() + dev.concord.sim.flows.Fluid.ATMOSPHERE, sh);
    }

    /**
     * What leaves a blowdown valve of each kilogram of that let go: let down to the outside's
     * pressure it flashes (the parcel's own sum), the steam lost to the air, the water left stronger
     * in what stays.
     */
    public dev.concord.sim.flows.Parcel blown() {
        dev.concord.sim.flows.Parcel all = water();
        return all.at(dev.concord.sim.flows.Fluid.ATMOSPHERE).heated(0).liquid();
    }

    /** What its blowdown valves may still let out before its next step (kg of what leaves them). */
    public double blowable() {
        double water = drum.water();
        if (water <= 1e-6) return 0;
        return blown().kg() * Math.max(0, water - blownKg) / water;
    }

    /** A blowdown valve let this much out (kg, as it left) this tick: so much of the drum's water went for it. */
    public void blew(double kg) {
        double out = blown().kg();
        if (kg > 0 && out > 1e-9) blownKg += kg / out * drum.water();
    }

    /**
     * What its steam carries as it leaves (shares, as steam's): what boils off, stronger in the steam
     * than in the water it's leaving (the phase's volatility), while there's any still to go.
     */
    public double[] steamShares() {
        var steam = dev.concord.sim.flows.Fluid.STEAM;
        var water = dev.concord.sim.flows.Fluid.WATER;
        double[] out = new double[steam.shares()];
        double base = drum.water() + drum.volatiles();
        if (base <= 1e-6 || water.phase() == null) return out;
        for (int j = 0; j < steam.carries().size(); j++) {
            int i = water.share(steam.carries().get(j));
            if (i < 0 || i >= drum.vapours.length) continue;
            double left = drum.vapours[i] - (i < drewVapours.length ? drewVapours[i] : 0);
            if (left > 1e-9) out[j] = water.phase().vapourShare(left / base);
        }
        return out;
    }

    /** A steam valve gave this steam this tick: its water as steam, and what it carried out of the drum's water. */
    public void drew(dev.concord.sim.flows.Parcel steam) {
        if (steam.kg() <= 0) return;
        var f = dev.concord.sim.flows.Fluid.STEAM;
        var water = dev.concord.sim.flows.Fluid.WATER;
        if (drewVapours.length < water.carries().size()) drewVapours = java.util.Arrays.copyOf(drewVapours, water.carries().size());
        double pure = steam.kg();
        for (int j = 0; j < f.carries().size(); j++) {
            int i = water.share(f.carries().get(j));
            double kg = steam.kg() * steam.share(j);
            if (i >= 0) drewVapours[i] += kg;
            pure -= kg;
        }
        drawnKg += Math.max(0, pure);
    }

    /** Scale on its plates: less of a fire's heat crosses into water thick with what steam left behind. */
    @Override
    public double contact() {
        return dev.concord.heat.Heat.CONTACT * Boiler.scale(drum.fouling());
    }

    /** The steam its valves may still draw before its next step (kg): what's in the drum, less what's gone this second. */
    public double drawable() {
        return Math.max(0, drum.steam() - drawnKg);
    }


    /** Heat a flue touching its shell gave its water this second (W). */
    public void flue(double watts) {
        flueHeat += Math.max(0, watts);
    }

    /** A fusible plug sits this far over the plate it guards (m). */
    public static final double PLUG_OVER = 0.1;

    /**
     * Where its crown's fusible plug is (m over its hollow's floor): over the highest heated plate, a
     * plate's own height in the hollow (a floor plate under it guards its floor). 0: nothing heats it.
     */
    public double crown() {
        if (shape == null) return 0;
        double top = -1;
        for (var e : took.entrySet()) if (e.getValue() > 0) top = Math.max(top, Math.max(0, e.getKey().getY() + 1.0 - shape.lowest()));
        if (top < 0) return 0;
        return Math.min(height(), Math.max(0, Math.min(top, height())) + PLUG_OVER);
    }

    /** The water a working boiler keeps over its crown (kg): the fusible plug's level, the tray's mark. */
    public double crownWater() {
        if (shape == null) return 0;
        double crown = crown();
        int[] layers = shape.layers();
        double v = 0;
        for (int i = 0; i < layers.length && i < crown; i++) v += layers[i] * Boiler.ROOM * Math.min(1, crown - i);
        return v * Boiler.WATER_DENSITY;
    }

    private void findShape() {
        if (!(level instanceof ServerLevel sl)) return;
        BoilerShape.Found found = BoilerShape.find(worldPosition.asLong(),
                c -> Boilers.part(sl, BlockPos.of(c)));
        shape = found;
        dirty = false;
        sinceShape = 0;
        cells.clear();
        if (found.formed()) for (long c : found.shell()) cells.add(BlockPos.of(c));
        else cells.add(worldPosition);
        Boilers.claim(sl, worldPosition, cells);
        // The drum is its hollow; its plate is its iron. Unformed, it keeps what it holds as it was.
        if (found.formed()) {
            int hollow = found.inside().size(), plate = found.shell().size();
            if (drum.room != hollow * Boiler.ROOM || drum.metal != plate * Boiler.METAL) resize(hollow, plate);
        }
        openFaces = 0;
        for (BlockPos p : cells) {
            for (Direction d : Direction.values()) {
                long q = p.relative(d).asLong();
                if (!found.shell().contains(q) && !found.inside().contains(q)) openFaces++;
            }
        }
    }

    /** A drum of another size holding what this one did, at its temperature; what no longer fits spills. */
    private void resize(int hollow, int plate) {
        double k = drum.kelvin();
        Boiler.Drum d = Boiler.Drum.of(hollow, plate, 0, k);
        double water = Math.min(drum.water(), d.room * Boiler.WATER_DENSITY * 0.95);
        d.fill(water, Math.min(k, Boiler.BOILS));
        // Hot past boiling it keeps its heat: the water's at the same temperature, its pressure with it.
        if (k > Boiler.BOILS) {
            d.heat += (water * Boiler.WATER_HEAT + d.metal) * (k - Boiler.BOILS);
            d.settle();
        }
        d.crown = drum.crown;
        d.carried = drum.carried;
        d.vapours = drum.vapours;
        drum = d;
        setChanged();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) {
            dev.concord.heat.Heat.add(level, worldPosition);
            Boilers.add(level, worldPosition);
            dirty = true;
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) {
            dev.concord.heat.Heat.remove(level, worldPosition);
            Boilers.remove(level, worldPosition);
        }
    }

    // ---- HeatBody: one body over its whole shell, held at the drum's temperature.

    @Override
    public double temperature() {
        return drum.kelvin();
    }

    @Override
    public void temperature(double kelvin) {
        // Held: Heat tells it what came in instead (took).
    }

    @Override
    public double capacity() {
        return drum.mass * Boiler.WATER_HEAT + drum.metal;
    }

    @Override
    public double loss() {
        return LAGGED * Math.max(1, openFaces);
    }

    @Override
    public double heatIn() {
        if (dirty || shape == null || ++sinceShape >= RESHAPE) findShape();
        return 0;
    }

    @Override
    public java.util.Collection<BlockPos> cells() {
        return cells.isEmpty() ? List.of(worldPosition) : cells;
    }

    @Override
    public boolean held() {
        return true;
    }

    @Override
    public void took(Map<BlockPos, Double> byCell, double lost) {
        took = new HashMap<>(byCell);
        this.lost = lost;
    }

    /** The hottest thing heating a plate from beside it (K): what Heat links it to, a firebox's inside. */
    private double hottest(BlockPos plate) {
        double most = 0;
        for (Direction d : Direction.values()) {
            if (level.getBlockEntity(plate.relative(d)) instanceof dev.concord.heat.HeatBody b && b != this) {
                most = Math.max(most, b.temperature());
            }
        }
        return most;
    }

    @Override
    public void heated(double seconds) {
        if (!(level instanceof ServerLevel sl)) return;
        // Heat onto plates over the water goes into the plates (the crown), the rest into the water;
        // what it gives back to something colder touching it, and through its lagging, comes out of the water.
        double wet = flueHeat - lost, dry = 0, gross = flueHeat;
        double water = level();
        boolean exposed = false;
        for (var e : took.entrySet()) {
            double w = e.getValue();
            if (w <= 0) {
                wet += w;
                continue;
            }
            gross += w;
            double covered = covered(e.getKey(), water);
            if (covered < 1) exposed = true;
            wet += w * covered;
            // The heat network gave this as if the plate stood at the water's temperature; a dry crown
            // hotter than that takes less, (fire − crown)/(fire − water) of it, and nothing once it's as
            // hot as what heats it (it climbed past the fire's own temperature). The rest goes along the
            // plate into the water.
            double fire = hottest(e.getKey()), toCrown = 1;
            if (fire > drum.kelvin()) toCrown = Math.max(0, Math.min(1, (fire - drum.crown) / (fire - drum.kelvin())));
            dry += w * (1 - covered) * toCrown;
            wet += w * (1 - covered) * (1 - toCrown);
        }
        heatIn = gross;
        flueHeat = 0;
        double valve = formed() ? safety(sl) : 0;
        double feedK = fedKg > 0 ? fedKgK / fedKg : Boiler.ZERO + 15;
        drum.dissolve(fedCarried);
        drum.absorb(fedVapours);
        java.util.Arrays.fill(fedCarried, 0);
        java.util.Arrays.fill(fedVapours, 0);
        // What the steam's carried off since the last second is out of the water; what its safety valve lets go takes its share to the air.
        double[] off = steamShares();
        Boiler.Step s = Boiler.step(drum, new Boiler.Inputs(wet, dry, drawnKg / seconds, fedKg / seconds, feedK, valve, plug, exposed, blownKg / seconds), seconds);
        blownKg = 0;
        for (int i = 0; i < drum.vapours.length; i++) {
            int j = dev.concord.sim.flows.Fluid.STEAM.share(dev.concord.sim.flows.Fluid.WATER.carries().get(i));
            double gone = (i < drewVapours.length ? drewVapours[i] : 0) + (j >= 0 ? s.vented() * off[j] : 0);
            drum.vapours[i] = Math.max(0, drum.vapours[i] - gone);
        }
        java.util.Arrays.fill(drewVapours, 0);
        fedRate = fedKg / seconds;
        steamOut = s.drawn() / seconds;
        vented = s.vented() / seconds;
        fedKg = fedKgK = drawnKg = 0;
        if (vented > 0) Boilers.plume(sl, this, vented);
        if (s.melted()) melted(sl);
        readings.add(sl.getGameTime() / 1000.0, drum.kelvin() - Boiler.ZERO, drum.gauge() / 1000, steamOut * 3600);
        setChanged();
        if (s.burst()) Boilers.burst(sl, this, s.stored());
    }

    /**
     * How much of a plate is under the water inside (0 to 1), the water this high over its hollow's
     * floor: a plate under the hollow is wet with any water on it, one beside it by the water up its
     * side, one over it only when it's full.
     */
    private double covered(BlockPos plate, double water) {
        double rel = plate.getY() - (shape == null ? worldPosition.getY() : shape.lowest());
        if (rel < 0) return Math.max(0, Math.min(1, water / 0.05));
        return Math.max(0, Math.min(1, water - rel));
    }

    /** The lowest setting among its safety valves (Pa over the outside's), 0 if it has none. */
    private double safety(ServerLevel sl) {
        double least = 0;
        for (long c : shape.safety()) {
            BlockState s = sl.getBlockState(BlockPos.of(c));
            if (s.getBlock() instanceof SafetyValveBlock) {
                double v = SafetyValveBlock.setting(s);
                least = least == 0 ? v : Math.min(least, v);
            }
        }
        return least;
    }

    /** The plug's gone: the steam through it puts out every fire under the shell. */
    private void melted(ServerLevel sl) {
        plug = false;
        for (BlockPos p : took.keySet()) {
            for (Direction d : Direction.values()) {
                if (sl.getBlockEntity(p.relative(d)) instanceof dev.concord.block.FireboxBlockEntity f) f.douse();
            }
        }
        sl.playSound(null, worldPosition, net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH, net.minecraft.sounds.SoundSource.BLOCKS, 1.5f, 0.6f);
        Component msg = Component.translatable("concord.boiler.plug_melted").withStyle(ChatFormatting.RED);
        for (var pl : sl.players()) if (pl.blockPosition().closerThan(worldPosition, 32)) pl.displayClientMessage(msg, false);
    }

    @Override
    public float[][] history() {
        return readings.snapshot();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("room", drum.room);
        tag.putDouble("metal", drum.metal);
        tag.putDouble("mass", drum.mass);
        tag.putDouble("heat", drum.heat);
        tag.putDouble("crown", drum.crown);
        tag.putBoolean("plug", plug);
        long[] bits = new long[drum.carried.length];
        for (int i = 0; i < bits.length; i++) bits[i] = Double.doubleToLongBits(drum.carried[i]);
        tag.putLongArray("carried", bits);
        long[] vb = new long[drum.vapours.length];
        for (int i = 0; i < vb.length; i++) vb[i] = Double.doubleToLongBits(drum.vapours[i]);
        tag.putLongArray("vapours", vb);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        drum = tag.contains("room") ? new Boiler.Drum(tag.getDouble("room"), tag.getDouble("metal"))
                : new Boiler.Drum(Math.max(1, tag.getInt("blocks")) * Boiler.ROOM, Math.max(1, tag.getInt("blocks")) * Boiler.METAL);
        drum.mass = tag.getDouble("mass");
        drum.heat = tag.getDouble("heat");
        drum.settle();
        drum.crown = tag.contains("crown") ? tag.getDouble("crown") : drum.kelvin();
        plug = tag.getBoolean("plug");
        long[] bits = tag.getLongArray("carried");
        drum.carried = new double[bits.length];
        for (int i = 0; i < bits.length; i++) drum.carried[i] = Double.longBitsToDouble(bits[i]);
        long[] vb = tag.getLongArray("vapours");
        drum.vapours = new double[vb.length];
        for (int i = 0; i < vb.length; i++) drum.vapours[i] = Double.longBitsToDouble(vb[i]);
    }
}
