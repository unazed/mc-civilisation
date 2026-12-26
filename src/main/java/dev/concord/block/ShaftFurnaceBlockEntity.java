package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.heat.FlueFire;
import dev.concord.heat.Heat;
import dev.concord.heat.Readings;
import dev.concord.settlement.Smelters;
import dev.concord.sim.Kiln;
import dev.concord.sim.Smelting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A shaft furnace's top, and the furnace as a heat body (the owner's design, 2026-12-22): the charge
 * and the shaft's gas at one temperature, its walls a body of their own beside it (they hold the
 * heat from one charge to the next: sim/Smelting), losing heat only through them and with the gas up
 * its flue. In the flue network it sits where a firebox would, as a kiln's crown does: its tuyeres
 * the inlet, the hot shaft a push of its own, and any blower at a tuyere another. What it's charged
 * with waits in it until it's lit; what it made waits in it until it's tapped. The rules are
 * sim/Smelting's; its place in the world, Smelters.
 */
public class ShaftFurnaceBlockEntity extends BlockEntity implements FlueFire {
    private final Smelting.Burn burn = new Smelting.Burn();
    private double temperature = Double.NaN, walls = Double.NaN;
    /** The flue's last reading: air through the tuyeres (kg/s; NaN: no flue), draught (Pa), what its gas takes (W/K). */
    private double flueAir = Double.NaN, draught, flueLoss;
    /** How far its air goes toward what its flue draws each second (as a coke oven's). */
    private static final double EASE = 0.4;
    private boolean outlet;
    private int smothered;
    /** Burning this long with its flue capped or gone, it goes out (s). */
    private static final int SMOTHERS = 30;
    /** Its shaft as last looked at: wall faces, tuyeres, height, cells. */
    private int faces, tuyeres, height, cells;
    /** Charged and not yet lit: ore and fuel by item id (items). */
    private final Map<String, Integer> ores = new LinkedHashMap<>();
    private final Map<String, Integer> fuels = new LinkedHashMap<>();
    /** Part of an ingot (by ingot's item id) and of a slag left over from the last tapping (kg): in the next. */
    private final Map<String, Double> left = new LinkedHashMap<>();
    private double slagLeft;
    /** What it was last lit with (items), and once it's tapped what of that it used up. */
    private final Map<String, Integer> lit = new LinkedHashMap<>();

    /** What the charge last tapped used up, by item id: its ore, and the fuel that burnt. */
    public Map<String, Integer> spent() {
        return Map.copyOf(lit);
    }

    /** What a tapping gives: whole ingots by item id (those there are any of), and slag (items). */
    public record Tapped(Map<String, Integer> ingots, int slag) {
        public int count() {
            int n = slag;
            for (int c : ingots.values()) n += c;
            return n;
        }
    }
    /** Its smelter is at its blowers until this game time. */
    private long tendedUntil;
    private final Readings readings = new Readings(3);

    public ShaftFurnaceBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.SHAFT_FURNACE_ENTITY.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) {
            Heat.add(level, worldPosition);
            dev.concord.heat.Flues.changed(level, worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) Heat.remove(level, worldPosition);
    }

    public Smelting.Burn burn() {
        return burn;
    }

    private void look() {
        if (!(level instanceof ServerLevel sl)) return;
        Kiln.Scan s = Smelters.scan(sl, worldPosition);
        faces = s.faces();
        tuyeres = s.vents();
        height = s.height();
        cells = Smelters.shaft(s) ? s.cells() : 0;
    }

    // ---- its charge ----

    /** Ore charged and not yet lit, by item id. */
    public Map<String, Integer> ores() {
        return java.util.Collections.unmodifiableMap(ores);
    }

    public int ore() {
        int n = 0;
        for (int c : ores.values()) n += c;
        return n;
    }

    /** Fuel charged and not yet lit (items), all of it. */
    public int fuel() {
        int n = 0;
        for (int c : fuels.values()) n += c;
        return n;
    }

    /** That by item id. */
    public Map<String, Integer> fuels() {
        return java.util.Collections.unmodifiableMap(fuels);
    }

    /** That as it burns (what's no fuel any more is left out). */
    public Map<String, Smelting.Part> parts() {
        Map<String, Smelting.Part> out = new LinkedHashMap<>();
        fuels.forEach((id, n) -> {
            dev.concord.sim.flows.Fuel f = spec(id);
            if (f != null) out.put(id, Smelting.Part.of(f, n));
        });
        return out;
    }

    private static dev.concord.sim.flows.Fuel spec(String id) {
        net.minecraft.world.item.Item item = dev.concord.settlement.Planting.item(id);
        return item == null ? null : dev.concord.settlement.Fuels.spec(item);
    }

    /** Whether what it's charged with would catch, lit now (gone out, it's only to be lit again). */
    public boolean catches() {
        return burn.phase == Smelting.Phase.OUT || Smelting.catches(parts().values(), temperature());
    }

    /** Ore its shaft holds (items). */
    public int holds() {
        look();
        return Smelting.holds(cells);
    }

    /** Whether an ore can go in with what's charged: iron's is smelted by itself (Smelting.together). */
    public boolean takes(String id) {
        Smelting.Ore ore = Smelting.ore(id);
        if (ore == null) return false;
        for (String in : ores.keySet()) {
            Smelting.Ore o = Smelting.ore(in);
            if (o != null && !Smelting.together(o.metal(), ore.metal())) return false;
        }
        return true;
    }

    /** Puts ore in while it isn't lit: how many went in. */
    public int addOre(String id, int count) {
        if (burn.phase == Smelting.Phase.BURNING || burn.phase == Smelting.Phase.DONE || !takes(id)) return 0;
        int in = Math.max(0, Math.min(count, holds() - ore()));
        if (in > 0) {
            ores.merge(id, in, Integer::sum);
            setChanged();
        }
        return in;
    }

    /** Puts a fuel in, up to so much fuel in all: how many went in. */
    public int addFuel(String id, int count, int upTo) {
        int in = Math.max(0, Math.min(count, upTo - fuel()));
        if (in > 0) {
            fuels.merge(id, in, Integer::sum);
            setChanged();
        }
        return in;
    }

    /** Lit with what it holds (gone out, it carries on with what it had, and what's been put in since stays for the next). */
    public void lit() {
        if (burn.phase != Smelting.Phase.OUT) {
            double kg = 0;
            Map<String, Double> metals = new LinkedHashMap<>();
            for (Map.Entry<String, Integer> e : ores.entrySet()) {
                Smelting.Ore o = Smelting.ore(e.getKey());
                kg += e.getValue() * Smelting.ORE_KG;
                if (o != null) metals.merge(o.metal(), e.getValue() * Smelting.ORE_KG * o.copper(), Double::sum);
            }
            burn.light(kg, metals, parts());
            lit.clear();
            lit.putAll(ores);
            fuels.forEach((id, n) -> lit.merge(id, n, Integer::sum));
            ores.clear();
            fuels.clear();
        } else {
            burn.light(0, 0, Map.of());
        }
        setChanged();
    }

    /** Its metal now as it would cast (kg by ingot: sim/Alloys), with what was left from the last tapping. */
    private Map<String, Double> cast() {
        Map<String, Double> kg = new LinkedHashMap<>(dev.concord.sim.Alloys.cast(burn.metals()));
        left.forEach((ingot, part) -> kg.merge(ingot, part, Double::sum));
        return kg;
    }

    /** What tapping it now would give: ingots and slag (items), with what was left from the last. */
    public Tapped tapped() {
        Map<String, Integer> ingots = new LinkedHashMap<>();
        cast().forEach((ingot, kg) -> {
            int n = (int) Math.floor(kg / Smelting.INGOT_KG + 1e-9);
            if (n > 0) ingots.put(ingot, n);
        });
        double slag = burn.slagKg() + burn.ore0 * (1 - burn.reduced) + slagLeft;
        return new Tapped(ingots, (int) Math.floor(slag / Smelting.SLAG_KG + 1e-9));
    }

    /** Tapped and raked out: the ingots and slag it gives. Fuel not burnt stays in for the next charge. */
    public Tapped tap() {
        if (burn.phase != Smelting.Phase.DONE) return new Tapped(Map.of(), 0);
        Tapped out = tapped();
        Map<String, Double> kg = cast();
        left.clear();
        kg.forEach((ingot, part) -> {
            double over = part - out.ingots().getOrDefault(ingot, 0) * Smelting.INGOT_KG;
            if (over > 1e-9) left.put(ingot, over);
        });
        slagLeft = burn.slagKg() + burn.ore0 * (1 - burn.reduced) + slagLeft - out.slag() * Smelting.SLAG_KG;
        burn.fuels.forEach((id, p) -> {
            if (p.items() > 0) fuels.merge(id, p.items(), Integer::sum);
            lit.computeIfPresent(id, (k, n) -> n > p.items() ? n - p.items() : null);
        });
        burn.emptied();
        setChanged();
        return out;
    }

    /** Its smelter works its blowers for so long. */
    public void tend(long ticks) {
        if (level != null) tendedUntil = Math.max(tendedUntil, level.getGameTime() + ticks);
    }

    public boolean tended() {
        return level != null && level.getGameTime() < tendedUntil;
    }

    // ---- its flue and air ----

    public boolean flued() {
        return !Double.isNaN(flueAir);
    }

    public boolean outlet() {
        return flued() && outlet;
    }

    /** Air its charge gets (kg/s): none unless its flue lets the gas out. */
    public double air() {
        return outlet() && burn.phase == Smelting.Phase.BURNING ? Smelting.air(flueAir, tuyeres) : 0;
    }

    public double draught() {
        return flued() ? draught : Double.NaN;
    }

    public int tuyeres() {
        return tuyeres;
    }

    /** The push of the blowers at its tuyeres (Pa), spread over them (one with none is open to the air at nothing). */
    public double blown() {
        if (!(level instanceof ServerLevel sl) || tuyeres <= 0) return 0;
        double sum = 0;
        for (BlockPos t : Smelters.tuyeres(sl, worldPosition)) {
            BlowerBlockEntity b = TuyereBlock.blower(sl, t);
            if (b == null) continue;
            double hand = tended() && !b.powered() ? BlowerBlockEntity.HAND_PA * Smelting.STROKE : 0;
            sum += Math.max(b.pascals(), hand);
        }
        return sum / tuyeres;
    }

    /** Blowers stand at its tuyeres (any, and any of them off a shaft). */
    public boolean[] blowers() {
        boolean any = false, powered = false;
        if (level instanceof ServerLevel sl) {
            for (BlockPos t : Smelters.tuyeres(sl, worldPosition)) {
                BlowerBlockEntity b = TuyereBlock.blower(sl, t);
                any |= b != null;
                powered |= b != null && b.powered();
            }
        }
        return new boolean[]{any, powered};
    }

    private double ambient() {
        return level == null ? 288.15 : Heat.ambient(level, worldPosition);
    }

    /** Its walls' temperature (K). */
    public double walls() {
        if (Double.isNaN(walls)) walls = ambient();
        return walls;
    }

    /** Its walls (and shaft) set to a temperature, as a furnace kept going has them (game tests). */
    public void warm(double kelvin) {
        walls = temperature = kelvin;
        setChanged();
    }

    // ---- as a heat body ----

    @Override
    public double temperature() {
        if (Double.isNaN(temperature) && level != null) temperature = ambient();
        return Double.isNaN(temperature) ? 288.15 : temperature;
    }

    @Override
    public void temperature(double kelvin) {
        temperature = kelvin;
    }

    @Override
    public double capacity() {
        return Math.max(1e4, burn.capacity() + cells * 1206.0);
    }

    /** Its walls carry its heat out (heatIn's exchange with them): the shaft itself barely loses any. */
    @Override
    public double loss() {
        return 1;
    }

    @Override
    public double exhaust() {
        return flued() ? flueLoss : 0;
    }

    @Override
    public double heatIn() {
        look();
        burn.step(temperature(), air(), 1);
        return burn.heat + Smelting.fromWalls(faces, walls(), temperature());
    }

    @Override
    public void heated(double seconds) {
        walls = Smelting.walls(faces, walls(), temperature(), ambient(), seconds);
        smothered = burn.phase == Smelting.Phase.BURNING && !outlet() ? smothered + 1 : 0;
        if (smothered > SMOTHERS) {
            burn.out();
            smothered = 0;
        }
        burn.settle();
        if (level != null) readings.add(level.getGameTime() / 1000.0, temperature() - 273.15, walls - 273.15, air() * 1000);
        setChanged();
    }

    @Override
    public float[][] history() {
        return readings.snapshot();
    }

    // ---- in its flue network ----

    @Override
    public double flueFuel() {
        return burn.gas;
    }

    /** Its tuyeres: open while it smelts, plugged with clay otherwise (never quite: as a kiln's vents shut). */
    @Override
    public double inletLoss() {
        double loss = Smelting.tuyereLoss(tuyeres);
        return burn.open() > 0 ? loss : loss * 1e4;
    }

    @Override
    public double inletBlown() {
        return Kiln.draught(height, temperature(), ambient()) + (burn.open() > 0 ? blown() : 0);
    }

    /** No mouth: its tuyeres are its only way in. */
    @Override
    public double mouthLoss() {
        return 1e9;
    }

    @Override
    public void flue(double air, double pascals, double kelvin, double exhaust) {
        double drawn = Math.max(0, air);
        flueAir = Double.isNaN(flueAir) ? drawn : flueAir + EASE * (drawn - flueAir);
        draught = pascals;
        flueLoss = Math.max(0, exhaust);
    }

    @Override
    public void noFlue() {
        flueAir = Double.NaN;
        outlet = false;
    }

    @Override
    public void outlet(boolean any) {
        outlet = any;
    }

    // ---- saved ----

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!Double.isNaN(temperature)) tag.putDouble("temperature", temperature);
        if (!Double.isNaN(walls)) tag.putDouble("walls", walls);
        tag.putString("phase", burn.phase.name());
        tag.putDouble("ore0", burn.ore0);
        tag.putDouble("copper0", burn.copper0);
        CompoundTag burning = new CompoundTag();
        burn.fuels.forEach((id, p) -> burning.putDouble(id, p.kg()));
        tag.put("fire", burning);
        tag.putDouble("ash", burn.ash);
        tag.putDouble("reduced", burn.reduced);
        tag.putDouble("hearth", burn.hearth);
        CompoundTag fuelled = new CompoundTag();
        fuels.forEach(fuelled::putInt);
        tag.put("fuels", fuelled);
        CompoundTag parts = new CompoundTag();
        left.forEach(parts::putDouble);
        tag.put("left", parts);
        CompoundTag mixed = new CompoundTag();
        burn.mix.forEach(mixed::putDouble);
        tag.put("mix", mixed);
        tag.putDouble("slagLeft", slagLeft);
        CompoundTag held = new CompoundTag();
        ores.forEach(held::putInt);
        tag.put("ores", held);
        CompoundTag was = new CompoundTag();
        lit.forEach(was::putInt);
        tag.put("lit", was);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("temperature")) temperature = tag.getDouble("temperature");
        if (tag.contains("walls")) walls = tag.getDouble("walls");
        try {
            burn.phase = Smelting.Phase.valueOf(tag.getString("phase"));
        } catch (IllegalArgumentException e) {
            burn.phase = Smelting.Phase.UNLIT;
        }
        burn.ore0 = tag.getDouble("ore0");
        burn.copper0 = tag.getDouble("copper0");
        burn.ash = tag.getDouble("ash");
        burn.fuels.clear();
        CompoundTag burning = tag.getCompound("fire");
        for (String id : burning.getAllKeys()) {
            dev.concord.sim.flows.Fuel f = spec(id);
            if (f != null && burning.getDouble(id) > 0) burn.fuels.put(id, new Smelting.Part(f, burning.getDouble(id)));
        }
        // Before any fuel would do (2026-12-22) it was charcoal alone.
        if (tag.getDouble("burning") > 0) burn.fuels.put(Smelters.CHARCOAL, new Smelting.Part(Smelting.CHARCOAL, tag.getDouble("burning")));
        burn.reduced = tag.getDouble("reduced");
        burn.hearth = tag.getDouble("hearth");
        fuels.clear();
        CompoundTag fuelled = tag.getCompound("fuels");
        for (String id : fuelled.getAllKeys()) if (fuelled.getInt(id) > 0) fuels.put(id, fuelled.getInt(id));
        if (tag.getInt("charcoal") > 0) fuels.merge(Smelters.CHARCOAL, tag.getInt("charcoal"), Integer::sum);
        lit.clear();
        CompoundTag was = tag.getCompound("lit");
        for (String id : was.getAllKeys()) lit.put(id, was.getInt(id));
        left.clear();
        CompoundTag parts = tag.getCompound("left");
        for (String id : parts.getAllKeys()) left.put(id, parts.getDouble(id));
        // Before bronze (2026-12-22) the part ingot was copper's alone.
        if (tag.getDouble("copperLeft") > 0) left.merge("minecraft:copper_ingot", tag.getDouble("copperLeft"), Double::sum);
        burn.mix.clear();
        CompoundTag mixed = tag.getCompound("mix");
        for (String id : mixed.getAllKeys()) burn.mix.put(id, mixed.getDouble(id));
        slagLeft = tag.getDouble("slagLeft");
        ores.clear();
        CompoundTag held = tag.getCompound("ores");
        for (String id : held.getAllKeys()) if (held.getInt(id) > 0) ores.put(id, held.getInt(id));
    }
}
