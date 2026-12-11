package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.SolarStill;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A solar still's pan and its work (sim/flows/SolarStill), a second at a time: it tops its pan up
 * from the water tanks against its sides (salt and all), the sun moves water from the pan to its
 * distillate, the distillate runs into the tank under it, and salt crusted out becomes salt, a
 * kilogram an item, up to a stack. Full of salt it stops until it's emptied. As a workshop's machine
 * it only gives: its workers take the salt.
 */
public class SolarStillBlockEntity extends BlockEntity implements dev.concord.structure.Machine {
    /** A salt item's weight (kg), and the most salt it keeps. */
    public static final double SALT_KG = 1;
    public static final int HOLDS = 64;
    private static final String SALT = "concord:salt";

    private SolarStill.State pan = new SolarStill.State(0, 0, 0, 0);
    private int salt;
    /** What it's giving now (kg/s), and why not if it isn't ("" while it is). */
    private double giving;
    private String idle = "no_water";
    private long steppedAt = -1, lookedAt = -1;
    private List<BlockPos> tanks = List.of();

    public SolarStillBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.SOLAR_STILL_ENTITY.get(), pos, state);
    }

    void serverTick(ServerLevel sl) {
        long now = sl.getGameTime();
        if (steppedAt >= 0 && now >= steppedAt && now - steppedAt < 20) return;
        double seconds = steppedAt < 0 || now < steppedAt ? 1 : Math.min(5, (now - steppedAt) / 20.0);
        steppedAt = now;
        SolarStill.State was = pan;
        boolean crusted = salt >= HOLDS && pan.crust() >= SALT_KG;
        // The pan topped up from the tanks beside it, looked for every ten seconds.
        if (lookedAt < 0 || now < lookedAt || now - lookedAt >= 200) {
            lookedAt = now;
            List<BlockPos> found = new ArrayList<>();
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos q = worldPosition.relative(d);
                if (sl.isLoaded(q) && sl.getBlockEntity(q) instanceof TankBlockEntity) found.add(q);
            }
            tanks = List.copyOf(found);
        }
        if (!crusted && !tanks.isEmpty() && SolarStill.room(pan) > 0.5) {
            // The pan's room is for water: sea water's salt comes along with it.
            // Whatever salt it carries (fresh = 1): the pan takes the parcel's water and its salt apart.
            dev.concord.sim.flows.Parcel got = dev.concord.liquid.LiquidStores.draw(sl, tanks, "water", 1, SolarStill.room(pan) * 1.04);
            pan = SolarStill.fill(pan, got);
        }
        BlockPos above = worldPosition.above();
        boolean sky = sl.canSeeSky(above);
        double sun = SolarStill.sun(sl.getDayTime(), sl.isRaining() && sl.isRainingAt(above), sky);
        double warmth = SolarStill.warmth(dev.concord.settlement.Soils.climate(sl, worldPosition).heat());
        double before = pan.fresh();
        // Pan and distillate come to the air's warmth over ten minutes.
        double air = dev.concord.heat.Heat.ambient(sl, worldPosition);
        pan = new SolarStill.State(pan.pan().stood(air, seconds, 600), pan.crust(), pan.kept().stood(air, seconds, 600));
        if (!crusted) pan = SolarStill.step(pan, sun, warmth, seconds);
        giving = (pan.fresh() - before) / seconds;
        // The distillate into the tank under it.
        BlockPos under = worldPosition.below();
        if (pan.fresh() > 0 && sl.getBlockEntity(under) instanceof TankBlockEntity) {
            double went = dev.concord.liquid.LiquidStores.pour(sl, under, pan.kept());
            pan = new SolarStill.State(pan.pan(), pan.crust(), pan.kept().less(went));
        }
        // The crust, a kilogram an item.
        int made = 0;
        double crust = pan.crust();
        while (crust >= SALT_KG && salt + made < HOLDS) {
            crust -= SALT_KG;
            made++;
        }
        if (made > 0) {
            salt += made;
            pan = new SolarStill.State(pan.pan(), crust, pan.kept());
            dev.concord.settlement.Workshops.counted(sl, worldPosition, SALT, false, made);
            BlockPos shop = dev.concord.settlement.Workshops.stationOf(sl, worldPosition);
            if (shop != null) dev.concord.settlement.Workshops.made(sl, shop, ConcordRegistry.SALT.get(), made, 0);
        }
        idle = giving > 0 ? "" : crusted ? "crusted" : !sky ? "no_sky" : pan.water() <= 0 ? "no_water"
                : pan.fresh() >= SolarStill.HOLDS - 1e-6 ? "full" : sun <= 0 ? "night" : "";
        if (!pan.equals(was) || made > 0) setChanged();
    }

    /** How it's doing, in a line: what its pan holds and how salty, what it's giving a game hour (or why not), its salt. */
    public Component status() {
        double water = pan.water(), share = water + pan.salt() <= 0 ? 0 : 100 * pan.salt() / (water + pan.salt());
        Component doing = idle.isEmpty() ? Component.translatable("concord.solar_still.giving", String.format(java.util.Locale.ROOT, "%.1f", giving * 50))
                : Component.translatable("concord.solar_still." + idle);
        return Component.translatable("concord.solar_still.status", String.format(java.util.Locale.ROOT, "%.1f", water),
                String.format(java.util.Locale.ROOT, "%.1f", share), doing, salt);
    }

    /** What its pan holds now. */
    public SolarStill.State pan() {
        return pan;
    }

    public int salt() {
        return salt;
    }

    // ---- as a workshop machine ----

    @Override
    public Map<String, Integer> holds() {
        return salt > 0 ? Map.of(SALT, salt) : Map.of();
    }

    @Override
    public int room(String item) {
        return 0;
    }

    @Override
    public int put(ItemStack stack) {
        return 0;
    }

    @Override
    public ItemStack take(String item, int n) {
        if (!item.equals(SALT) || n <= 0 || salt <= 0) return ItemStack.EMPTY;
        int took = Math.min(n, salt);
        salt -= took;
        setChanged();
        return new ItemStack(ConcordRegistry.SALT.get(), took);
    }

    @Override
    public int size() {
        return HOLDS;
    }

    /** The sun's heat going into its water now (W): what its recipe's joules a salt are counted in. */
    @Override
    public double drive() {
        return giving * SolarStill.LATENT;
    }

    private static long[] bits(dev.concord.sim.flows.Parcel p) {
        double[] kept = p.kept();
        long[] out = new long[kept.length];
        for (int i = 0; i < out.length; i++) out[i] = Double.doubleToLongBits(kept[i]);
        return out;
    }

    private static dev.concord.sim.flows.Parcel parcel(long[] bits) {
        double[] kept = new double[bits.length];
        for (int i = 0; i < kept.length; i++) kept[i] = Double.longBitsToDouble(bits[i]);
        return dev.concord.sim.flows.Parcel.kept("water", kept);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putLongArray("pan", bits(pan.pan()));
        tag.putLongArray("kept", bits(pan.kept()));
        tag.putDouble("crust", pan.crust());
        tag.putInt("salt", salt);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        // Before the pan was a parcel it was kept as kilograms of water and of salt.
        pan = tag.contains("pan") ? new SolarStill.State(parcel(tag.getLongArray("pan")), tag.getDouble("crust"), parcel(tag.getLongArray("kept")))
                : new SolarStill.State(tag.getDouble("water"), tag.getDouble("dissolved"), tag.getDouble("crust"), tag.getDouble("fresh"));
        salt = tag.getInt("salt");
    }
}
