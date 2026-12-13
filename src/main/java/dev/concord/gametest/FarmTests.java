package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.data.VillagerRecord;
import dev.concord.room.Box;
import dev.concord.settlement.Farms;
import dev.concord.settlement.Labour;
import dev.concord.settlement.Walking;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

import static dev.concord.gametest.Yard.Step.hold;
import static dev.concord.gametest.Yard.Step.until;

/**
 * A farmer at work in a real world, with a body (WorkGoal) and without one (Unseen), through
 * the one plan (FarmerWork). Each case runs twice, the same setup and the same checks, so
 * the two must come to the same thing. A 3 × 3 field of farmland east of the farm's controller,
 * the stockpile's barrels empty, the clock at 09:00 (the standard shift); crops are set ripe by hand,
 * as random ticks are off in a test world. No Logistics, so seed for sowing comes from the
 * stockpile, and the harvest is hauled as soon as nothing's left to pick.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class FarmTests {
    private FarmTests() {
    }

    private static final BlockPos FARM = new BlockPos(4, 0, 10);
    private static final int X0 = 6, Z0 = 9, SIDE = 3, PLOTS = SIDE * SIDE;

    private static List<BlockPos> plots() {
        List<BlockPos> out = new ArrayList<>();
        for (int x = 0; x < SIDE; x++) for (int z = 0; z < SIDE; z++) out.add(new BlockPos(X0 + x, -1, Z0 + z));
        return out;
    }

    /** The yard with a farm on it and the first villager pinned to it, on shift. */
    private static Yard farm(GameTestHelper helper, boolean bodies, String name, boolean ripe, boolean fenced) {
        Yard y = Yard.found(helper, bodies, name);
        if (y == null) return null;
        for (BlockPos p : plots()) {
            helper.setBlock(p, Blocks.FARMLAND);
            if (ripe) helper.setBlock(p.above(), ((CropBlock) Blocks.WHEAT).getStateForAge(7));
        }
        if (fenced) {
            // Glass three high round the field (two would be climbed from the top of the
            // controller), the controller outside it: no plot can be walked to.
            for (int x = X0 - 1; x <= X0 + SIDE; x++) for (int z = Z0 - 1; z <= Z0 + SIDE; z++) {
                if (x != X0 - 1 && x != X0 + SIDE && z != Z0 - 1 && z != Z0 + SIDE) continue;
                for (int h = 0; h <= 2; h++) helper.setBlock(new BlockPos(x, h, z), Blocks.GLASS);
            }
        }
        y.place(FARM, ConcordRegistry.FARM.get());
        // The working boundary over the field, as the marking tool saves one (trimmed to the plots' height).
        BlockPos a = y.abs(new BlockPos(X0, -1, Z0)), b = y.abs(new BlockPos(X0 + SIDE - 1, -1, Z0 + SIDE - 1));
        y.data.setMarks(y.dim, y.abs(FARM), List.of(Box.of(a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ())));
        Farms.forget(y.level, y.abs(FARM));
        y.clock(9, 0);
        y.staff(FARM, y.worker());
        return y;
    }

    private static int ripe(Yard y) {
        int n = 0;
        for (BlockPos p : plots()) if (Farms.ripe(y.level, y.abs(p))) n++;
        return n;
    }

    /** Plots with a crop that isn't ripe: sown. */
    private static int sown(Yard y) {
        int n = 0;
        for (BlockPos p : plots()) {
            BlockState st = y.level.getBlockState(y.abs(p).above());
            if (st.getBlock() instanceof CropBlock c && !c.isMaxAge(st)) n++;
        }
        return n;
    }

    private static String state(Yard y, VillagerRecord v) {
        return String.format(java.util.Locale.ROOT, "%d ripe, %d sown, stockpile %d wheat %d seed, %s holds %d, status %s",
                ripe(y), sown(y), y.stocked(Items.WHEAT), y.stocked(Items.WHEAT_SEEDS), v.name(), y.hands(v).carriedCount(),
                Labour.status(y.level, v, y.abs(FARM)));
    }

    // ---- harvest, haul, sow ----

    /**
     * Nine ripe plots: the farmer picks them all, hauls the wheat and seed to the stockpile, and
     * sows every plot again from the seed now there. Nine wheat stocked (one a plot), nothing left
     * in hand.
     */
    private static void harvests(GameTestHelper helper, boolean bodies, String name) {
        Yard y = farm(helper, bodies, name, true, false);
        if (y == null) return;
        VillagerRecord v = y.worker();
        y.run(until("harvested, hauled and sown again", 2400, () -> {
            String e = y.embodied(v);
            if (e != null) return e;
            boolean done = ripe(y) == 0 && sown(y) == PLOTS && y.stocked(Items.WHEAT) == PLOTS && y.hands(v).carriedCount() == 0;
            return done ? null : state(y, v);
        }).then(() -> y.log("harvest: %s", state(y, v))));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "farm_harvest_body", timeoutTicks = 2600)
    public static void aFarmerHarvestsHaulsAndSowsWithABody(GameTestHelper helper) {
        harvests(helper, true, "farm harvest, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "farm_harvest_unseen", timeoutTicks = 2600)
    public static void aFarmerHarvestsHaulsAndSowsWithoutABody(GameTestHelper helper) {
        harvests(helper, false, "farm harvest, unseen");
    }

    // ---- its own store ----

    private static final BlockPos BARREL = new BlockPos(5, 0, 13);

    /**
     * A barrel in the farm's range is its store, with a load of wheat already in it. The farmer carts
     * that load to the stockpile first; the nine plots' wheat then goes into the barrel, not the
     * stockpile (under a load, it waits there), and the seed still reaches the stockpile to be sown from.
     */
    private static void stores(GameTestHelper helper, boolean bodies, String name) {
        Yard y = farm(helper, bodies, name, true, false);
        if (y == null) return;
        helper.setBlock(BARREL, Blocks.BARREL);
        BlockPos barrel = y.abs(BARREL);
        y.data.setStore(y.dim, y.abs(FARM), barrel, dev.concord.settlement.Stores.OUT);
        dev.concord.settlement.Stores.put(y.level, barrel, new net.minecraft.world.item.ItemStack(Items.WHEAT, 64));
        VillagerRecord v = y.worker();
        y.run(until("a load carted, the harvest stored", 2400, () -> {
            String e = y.embodied(v);
            if (e != null) return e;
            int kept = dev.concord.settlement.Stores.held(y.level, barrel);
            boolean done = ripe(y) == 0 && sown(y) == PLOTS && y.stocked(Items.WHEAT) == 64 && kept == PLOTS && y.hands(v).carriedCount() == 0;
            return done ? null : state(y, v) + ", barrel " + kept;
        }).then(() -> y.log("store: %s", state(y, v))));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "farm_store_body", timeoutTicks = 2600)
    public static void aFarmWithAStoreCartsALoadAndStoresTheHarvestWithABody(GameTestHelper helper) {
        stores(helper, true, "farm store, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "farm_store_unseen", timeoutTicks = 2600)
    public static void aFarmWithAStoreCartsALoadAndStoresTheHarvestWithoutABody(GameTestHelper helper) {
        stores(helper, false, "farm store, unseen");
    }

    // ---- no seed ----

    /**
     * Bare farmland and no seed anywhere: nothing is sown and nothing is carried for 600 ticks. Then
     * nine seeds go into the stockpile, and the farmer sows every plot from them.
     */
    private static void waitsForSeed(GameTestHelper helper, boolean bodies, String name) {
        Yard y = farm(helper, bodies, name, false, false);
        if (y == null) return;
        VillagerRecord v = y.worker();
        y.run(hold("nothing sown without seed", 600, () -> {
            String e = y.embodied(v);
            if (e != null) return e;
            if (!y.abs(FARM).equals(y.now(v).workplace())) return v.name() + " lost the job";
            return sown(y) == 0 && y.hands(v).carriedCount() == 0 ? null : state(y, v);
        }).then(() -> y.stock(Items.WHEAT_SEEDS, PLOTS)), until("sown once seed came", 1500, () -> {
            boolean done = sown(y) == PLOTS && y.stocked(Items.WHEAT_SEEDS) == 0 && y.hands(v).carriedCount() == 0;
            return done ? null : state(y, v);
        }).then(() -> y.log("seed: %s", state(y, v))));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "farm_seed_body", timeoutTicks = 2300)
    public static void aFarmerWithoutSeedWaitsThenSowsWithABody(GameTestHelper helper) {
        waitsForSeed(helper, true, "farm seed, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "farm_seed_unseen", timeoutTicks = 2300)
    public static void aFarmerWithoutSeedWaitsThenSowsWithoutABody(GameTestHelper helper) {
        waitsForSeed(helper, false, "farm seed, unseen");
    }

    // ---- out of reach ----

    /**
     * The field fenced off with glass, the controller outside: no plot can be walked to (the reach
     * check is from the top of the controller), so the farmer, still pinned there, picks nothing.
     */
    private static void fencedOff(GameTestHelper helper, boolean bodies, String name) {
        Yard y = farm(helper, bodies, name, true, true);
        if (y == null) return;
        VillagerRecord v = y.worker();
        y.run(hold("nothing picked behind the fence", 1200, () -> {
            String e = y.embodied(v);
            if (e != null) return e;
            if (!y.abs(FARM).equals(y.now(v).workplace())) return v.name() + " lost the job";
            boolean untouched = ripe(y) == PLOTS && y.hands(v).carriedCount() == 0 && y.stocked(Items.WHEAT) == 0;
            return untouched ? null : state(y, v);
        }).then(() -> y.log("fenced: %s, %d of %d plots unreachable", state(y, v),
                Farms.unreachable(y.level, y.data, y.abs(FARM)).size(), PLOTS)));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "farm_fenced_body", timeoutTicks = 1400)
    public static void aFencedOffFieldIsLeftAloneWithABody(GameTestHelper helper) {
        fencedOff(helper, true, "farm fenced, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "farm_fenced_unseen", timeoutTicks = 1400)
    public static void aFencedOffFieldIsLeftAloneWithoutABody(GameTestHelper helper) {
        fencedOff(helper, false, "farm fenced, unseen");
    }
    // ---- a crop in the middle ----

    /**
     * Every plot sown and only the middle one ripe: the farmer walks into the field from outside,
     * picks it, and hauls its wheat to the stockpile, straight away with a body or without. Without
     * one the walk is measured to the plot's own stand spots (Farms.destination: the crop's cell and
     * those beside it, over farmland), as a body walks it and the reach check looks for it; a cell
     * standable round the plot (a full face underfoot) there is none of.
     */
    private static void middle(GameTestHelper helper, boolean bodies, String name) {
        Yard y = farm(helper, bodies, name, false, false);
        if (y == null) return;
        BlockPos mid = new BlockPos(X0 + SIDE / 2, -1, Z0 + SIDE / 2);
        for (BlockPos p : plots()) helper.setBlock(p.above(), ((CropBlock) Blocks.WHEAT).getStateForAge(p.equals(mid) ? 7 : 0));
        VillagerRecord v = y.worker();
        BlockPos outside = Walking.standNear(y.level, y.abs(FARM));
        Walking.Walk walk = Walking.walk(y.level, outside, Farms.destination(y.level, y.abs(mid)));
        y.log("a walk from %s to the middle plot measures %s", outside == null ? "-" : outside.toShortString(),
                walk == null ? "nothing" : String.format(java.util.Locale.ROOT, "%.1f blocks", walk.blocks()));
        y.run(until("the middle crop picked and stocked", 1500, () -> {
            String e = y.embodied(v);
            if (e != null) return e;
            if (walk == null) return "no walk measured to the middle plot";
            boolean done = !Farms.ripe(y.level, y.abs(mid)) && y.stocked(Items.WHEAT) == 1 && y.hands(v).carriedCount() == 0;
            return done ? null : state(y, v);
        }).then(() -> y.log("middle: %s", state(y, v))));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "farm_middle_body", timeoutTicks = 1700)
    public static void aCropInTheMiddleOfAFieldIsPickedWithABody(GameTestHelper helper) {
        middle(helper, true, "farm middle, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "farm_middle_unseen", timeoutTicks = 1700)
    public static void aCropInTheMiddleOfAFieldIsPickedWithoutABody(GameTestHelper helper) {
        middle(helper, false, "farm middle, unseen");
    }
}
