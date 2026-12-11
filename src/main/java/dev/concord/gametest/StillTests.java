package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.StillReceiverBlock;
import dev.concord.block.StillReceiverBlockEntity;
import dev.concord.block.TarStillBlockEntity;
import dev.concord.data.ConcordData;
import dev.concord.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A tar still in the world, run by itself: its pot over a firebox of planks, tar from a source against
 * its west side, its worm east of it with water from a source under it, a receiver for each cut round
 * the worm, a pitch bay south of the pot. The tar stops after 80 s (40 kg): the pot shuts its cock with
 * what it has, heats, and its first cut comes over through the worm into the light oil's receiver.
 * Logs what it measured ("still test ...").
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class StillTests {
    private StillTests() {
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");
    private static final BlockPos POT = new BlockPos(2, 2, 2), FIRE = POT.below(), TAR = POT.west(), WORM = POT.east(), BAY = POT.south();

    private static void build(GameTestHelper helper) {
        Build.firebox(helper, FIRE, Items.OAK_PLANKS, 64);
        helper.setBlock(POT, ConcordRegistry.TAR_STILL.get().defaultBlockState());
        helper.setBlock(TAR, ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        dev.concord.block.FeedBlockEntity tar = helper.getBlockEntity(TAR);
        tar.set("tar", 0.5, 100e3, 15);
        helper.setBlock(WORM, ConcordRegistry.STILL_WORM.get().defaultBlockState());
        helper.setBlock(WORM.below(), ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        dev.concord.block.FeedBlockEntity water = helper.getBlockEntity(WORM.below());
        water.set("water", 1.0, 100e3, 15);
        BlockPos[] receivers = {WORM.east(), WORM.north(), WORM.south(), WORM.east().above()};
        for (int i = 0; i < receivers.length; i++) {
            helper.setBlock(receivers[i], ConcordRegistry.STILL_RECEIVER.get().defaultBlockState().setValue(StillReceiverBlock.CUT, i));
        }
        helper.setBlock(BAY, ConcordRegistry.PITCH_BAY.get().defaultBlockState());
    }

    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * 15)
    public static void aStillRunByItselfTakesItsFirstCutIntoItsReceiver(GameTestHelper helper) {
        build(helper);
        var level = helper.getLevel();
        BlockPos pot = helper.absolutePos(POT);
        ConcordData data = ConcordData.get(level.getServer());
        data.setAutomatic(SettlementService.dimensionId(level), pot, true);
        double[] seen = new double[4]; // most charged (kg), hottest pot (°C), most cooling water (kg/s), most light oil held (kg)
        helper.runAfterDelay(20 * 80, () -> helper.setBlock(TAR, Blocks.AIR.defaultBlockState()));
        helper.succeedWhen(() -> {
            TarStillBlockEntity t = helper.getBlockEntity(POT);
            StillReceiverBlockEntity light = helper.getBlockEntity(WORM.east());
            seen[0] = Math.max(seen[0], t.batch().charge);
            seen[1] = Math.max(seen[1], t.batch().kelvin - 273.15);
            seen[2] = Math.max(seen[2], t.water());
            seen[3] = Math.max(seen[3], light.held());
            if (seen[0] < dev.concord.block.TarStillBlockEntity.LEAST || t.charging() || seen[3] < 0.05) {
                helper.fail(String.format("not yet: charged %.1f kg (charging %s), pot %.0f °C, head %.0f °C, %.1f kW, water %.0f g/s, light oil %.2f kg, spilt %.1f g/s, lost %.1f g/s",
                        seen[0], t.charging(), seen[1], t.batch().head(), t.heat() / 1000, seen[2] * 1000, seen[3], t.spilt() * 1000, t.vapourLost() * 1000));
            }
            LOG.info("still test: charged {} kg, pot {} °C, {} kW, cooling water {} g/s, light oil {} kg",
                    String.format("%.1f", seen[0]), Math.round(seen[1]), Math.round(t.heat() / 1000), Math.round(seen[2] * 1000), String.format("%.2f", seen[3]));
            // It condensed what came over: none lost for want of water, none spilt.
            Build.between(helper, "vapour lost (g/s)", t.vapourLost() * 1000, 0, 1);
            Build.between(helper, "spilt (g/s)", t.spilt() * 1000, 0, 1);
        });
    }

    /**
     * A still worked by hand (nobody comes) on a gas burner: coal gas from a source west of the burner,
     * its flue east and up, tar for 40 s from a source north of the pot. The cock shuts once the tar
     * stops, and the burner, lit by the gas, heats the pot by contact.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * 4)
    public static void aGasBurnerHeatsAStillOnIt(GameTestHelper helper) {
        BlockPos burner = new BlockPos(2, 1, 2), pot = burner.above(), tar = pot.north();
        helper.setBlock(burner, ConcordRegistry.GAS_BURNER.get().defaultBlockState());
        helper.setBlock(burner.west(), ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        dev.concord.block.FeedBlockEntity gas = helper.getBlockEntity(burner.west());
        gas.set("coal_gas", 0.01, 3000, 15);
        Build.flue(helper, burner.east(), net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.UP);
        for (int y = 2; y <= 5; y++) Build.flue(helper, new BlockPos(3, y, 2), net.minecraft.core.Direction.DOWN, net.minecraft.core.Direction.UP);
        helper.setBlock(pot, ConcordRegistry.TAR_STILL.get().defaultBlockState());
        helper.setBlock(tar, ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        dev.concord.block.FeedBlockEntity t = helper.getBlockEntity(tar);
        t.set("tar", 0.5, 100e3, 15);
        helper.<TarStillBlockEntity>getBlockEntity(pot).charge(true);
        helper.runAfterDelay(20 * 40, () -> helper.setBlock(tar, Blocks.AIR.defaultBlockState()));
        double[] burnt = new double[1];
        helper.succeedWhen(() -> {
            TarStillBlockEntity still = helper.getBlockEntity(pot);
            dev.concord.block.GasBurnerBlockEntity b = helper.getBlockEntity(burner);
            burnt[0] = Math.max(burnt[0], b.burnt());
            double c = still.batch().kelvin - 273.15;
            if (still.charging() || still.batch().charge < 5 || burnt[0] < 1e-3 || c < 60) {
                helper.fail(String.format("not yet: charged %.1f kg (charging %s), burnt %.1f g/s, burner %.0f °C, pot %.0f °C",
                        still.batch().charge, still.charging(), burnt[0] * 1000, b.temperature() - 273.15, c));
            }
            LOG.info("still test, gas burner: charged {} kg, burnt {} g/s, burner {} °C, pot {} °C",
                    String.format("%.1f", still.batch().charge), Math.round(burnt[0] * 1000), Math.round(b.temperature() - 273.15), Math.round(c));
        });
    }

    /**
     * The whole of it, coal to pitch, by hand (nobody comes): the by-product test's oven and condenser,
     * its tar tap piped along and down into a still's pot beside the oven, the still's worm, a receiver
     * for each cut and a pitch bay round it (the oven as `heated` makes it). The charge cokes through; its tar, held at the tap, is run
     * into the pot when the cock's opened; the firebox is stoked then and kept in; the run-off is turned
     * at each cut as the head climbs (the screen's Turn); the pitch is drawn hot into the bay (Draw),
     * sets, and is broken out. Every cut has something in its receiver, and what went into the pot
     * came out as distillate and pitch. Logs what it measured ("coal to pitch test ...").
     * One of the long two (see {@link #longOnes}).
     */
    public static void anOvensTarIsDistilledThroughEveryCutDownToPitch(GameTestHelper helper) {
        ByProductTests.build(helper);
        heated(helper);
        BlockPos pot = new BlockPos(6, 1, 1), fire = pot.below(), bay = pot.north(), worm = pot.south();
        BlockPos[] receivers = {worm.south(), worm.south().above(), worm.south().above(2), worm.south().above(3)};
        // The tar's way: from the tap's east side along the front, round the corner and down onto the pot.
        Build.pipe(helper, new BlockPos(4, 2, 0), net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.EAST);
        Build.pipe(helper, new BlockPos(5, 2, 0), net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.EAST);
        Build.pipe(helper, new BlockPos(6, 2, 0), net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.SOUTH);
        Build.pipe(helper, new BlockPos(6, 2, 1), net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.DOWN);
        helper.setBlock(fire, ConcordRegistry.FIREBOX.get().defaultBlockState());
        helper.setBlock(pot, ConcordRegistry.TAR_STILL.get().defaultBlockState());
        helper.setBlock(bay, ConcordRegistry.PITCH_BAY.get().defaultBlockState());
        helper.setBlock(worm, ConcordRegistry.STILL_WORM.get().defaultBlockState());
        helper.setBlock(worm.below(), ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        dev.concord.block.FeedBlockEntity water = helper.getBlockEntity(worm.below());
        water.set("water", 1.0, 100e3, 15);
        for (int i = 0; i < receivers.length; i++) {
            helper.setBlock(receivers[i], ConcordRegistry.STILL_RECEIVER.get().defaultBlockState().setValue(StillReceiverBlock.CUT, i));
        }
        var level = helper.getLevel();
        BlockPos top = helper.absolutePos(ByProductTests.TOP), still = helper.absolutePos(pot);
        ConcordData data = ConcordData.get(level.getServer());
        helper.runAfterDelay(60, () -> {
            dev.concord.block.BeehiveOvenBlockEntity k = helper.getBlockEntity(ByProductTests.TOP);
            k.warm(dev.concord.sim.Coking.IGNITES + 300);
            dev.concord.settlement.Beehives.forget(level, top);
            String why = dev.concord.settlement.Beehives.light(level, data, top);
            if (why != null) helper.fail("it wouldn't light: " + why);
        });
        // 0 coking, 1 charging, 2 running, 3 drawn and setting, 4 done; seconds in each; the charge (kg), the oven's tar (kg), pitch drawn (kg), pitch broken out
        int[] stage = {0}, quiet = {0};
        double[] coked = {0};
        int[] seconds = new int[5];
        double[] seen = new double[4];
        Build.eachTick(helper, () -> {
            if (level.getGameTime() % 20 != 0 || stage[0] > 3) return;
            seconds[stage[0]]++;
            dev.concord.block.BeehiveOvenBlockEntity k = helper.getBlockEntity(ByProductTests.TOP);
            TarStillBlockEntity t = helper.getBlockEntity(pot);
            dev.concord.block.FireboxBlockEntity box = helper.getBlockEntity(fire);
            double[] cuts = dev.concord.settlement.TarStills.cuts(level, still);
            switch (stage[0]) {
                case 0 -> {
                    // The charge's gas has stopped for a minute (coked through, or the last of it too cool to
                    // give any more): the cock opened on what the tap holds, the firebox stoked.
                    // (A minute after: the last of the tar's still settling out in the condenser.)
                    quiet[0] = k.burn().phase == dev.concord.sim.Coking.Phase.DONE || (k.piped()[0] > 0.5 && k.offtaken() < 1e-3) ? quiet[0] + 1 : 0;
                    if (quiet[0] < 60) return;
                    seen[1] = k.piped()[0];
                    coked[0] = k.burn().progress();
                    t.charge(true);
                    box.put(new net.minecraft.world.item.ItemStack(Items.OAK_PLANKS, 64));
                    dev.concord.heat.Flues.changed(level, helper.absolutePos(fire));
                    stage[0] = 1;
                }
                case 1 -> {
                    if (t.charging()) return;
                    seen[0] = t.batch().charge;
                    stage[0] = 2;
                }
                case 2 -> {
                    // The hand at the still: the fire kept in, the run-off turned to the cut the head's in, the pitch drawn at the end.
                    if (!box.lit() && seconds[2] % 30 == 0) box.put(new net.minecraft.world.item.ItemStack(Items.OAK_PLANKS, 64));
                    int cut = dev.concord.settlement.TarStills.current(t, cuts);
                    if (cut != t.runoff()) t.turn(cut);
                    if (t.ended(cuts[cuts.length - 1])) {
                        double left = t.batch().left();
                        if (dev.concord.settlement.TarStills.draw(level, still)) {
                            seen[2] = left;
                            stage[0] = 3;
                        }
                    }
                }
                default -> {
                    for (var stack : dev.concord.settlement.TarStills.breakOut(level, still, 64)) seen[3] += stack.getCount();
                    dev.concord.block.PitchBayBlockEntity b = helper.getBlockEntity(bay);
                    // All of it set, and broken out as far as it makes whole pieces.
                    if (b.hot() < 0.01 && b.set() == 0 && seen[3] >= Math.floor(seen[2])) stage[0] = 4;
                }
            }
        });
        helper.succeedWhen(() -> {
            TarStillBlockEntity t = helper.getBlockEntity(pot);
            double[] held = new double[receivers.length];
            double distilled = 0;
            for (int i = 0; i < receivers.length; i++) {
                held[i] = helper.<StillReceiverBlockEntity>getBlockEntity(receivers[i]).held();
                distilled += held[i];
            }
            if (stage[0] < 4) {
                dev.concord.block.BeehiveOvenBlockEntity k = helper.getBlockEntity(ByProductTests.TOP);
                helper.fail(String.format("not yet: oven %s %.0f%% at %.0f °C, walls %.0f °C, %d heating walls, raw %.1f g/s; stage %d (coked %d s, charging %d s, running %d s, setting %d s), oven's tar %.2f kg, charged %.2f kg, pot %.0f °C, head %.0f °C, %.1f kW, cuts %.2f %.2f %.2f %.2f kg, spilt %.1f g/s, pitch drawn %.2f kg, broken out %.0f",
                        k.burn().phase, k.burn().progress() * 100, k.temperature() - 273.15, k.walls() - 273.15, k.heaters(), k.offtaken() * 1000,
                        stage[0], seconds[0], seconds[1], seconds[2], seconds[3], seen[1], seen[0], t.batch().kelvin - 273.15, t.batch().head(), t.heat() / 1000,
                        held[0], held[1], held[2], held[3], t.spilt() * 1000, seen[2], seen[3]));
            }
            LOG.info("coal to pitch test: {}% coked when its gas stopped; coked in {} s, {} kg of tar off the charge, {} kg run into the pot, run {} s, cuts {} / {} / {} / {} kg, pitch {} kg drawn, {} broken out after {} s",
                    Math.round(coked[0] * 100), seconds[0], String.format("%.2f", seen[1]), String.format("%.2f", seen[0]), seconds[2],
                    String.format("%.2f", held[0]), String.format("%.2f", held[1]), String.format("%.2f", held[2]), String.format("%.2f", held[3]),
                    String.format("%.2f", seen[2]), Math.round(seen[3]), seconds[3]);
            Measured.record("byproduct.burn.seconds", seconds[0] - 60);
            Measured.record("byproduct.tar.grams", Math.round(seen[0] * 1000));
            // The pot got the oven's tar (some stays wetting the pipes), and it all came out again: distillate and pitch.
            Build.between(helper, "run into the pot, of the oven's tar", seen[0] / seen[1], 0.6, 1.02);
            Build.between(helper, "distillate and pitch, of the charge", (distilled + seen[2]) / seen[0], 0.9, 1.02);
            for (int i = 0; i < held.length; i++) {
                if (held[i] < 0.02) helper.fail("nothing in the receiver for " + dev.concord.sim.TarStill.CUTS.get(i));
            }
            // The oven coked right through on its own gas, its walls still hot.
            Build.between(helper, "coked when the still was charged (%)", coked[0] * 100, 99, 100);
            // None of the pitch is thrown away: whole pieces broken out, what's short of one kept in the bay.
            Build.between(helper, "pitch broken out and kept, of what was drawn", (seen[3] + helper.<dev.concord.block.PitchBayBlockEntity>getBlockEntity(bay).scrap()) / seen[2], 0.99, 1.01);
            // About half a charge is pitch (the boiling curve's end).
            Build.between(helper, "pitch, of the charge", seen[2] / seen[0], 0.5, 0.65);
        });
    }

    /**
     * A barrel's worth of tar (150 l) run through a still by hand (nobody comes): the first test's
     * still, its cock opened, the tar stopped once the pot has a barrel of it; the fire kept in and the
     * run-off turned at each cut until what's left is pitch. How long the run took is kept for the
     * journal (Measured). Logs what it measured ("barrel run test ...").
     * One of the long two (see {@link #longOnes}).
     */
    public static void aBarrelOfTarIsRunDownToPitch(GameTestHelper helper) {
        build(helper);
        var level = helper.getLevel();
        BlockPos still = helper.absolutePos(POT);
        double barrel = dev.concord.sim.JournalFigures.BARREL_OF_TAR;
        helper.<TarStillBlockEntity>getBlockEntity(POT).charge(true);
        TickWatch watch = Boolean.getBoolean("concord.stress") ? TickWatch.start(helper, "tar", 6000) : null;
        int[] stage = {0}, seconds = new int[2]; // 0 charging, 1 running, 2 run; seconds in each
        Build.eachTick(helper, () -> {
            if (level.getGameTime() % 20 != 0 || stage[0] > 1) return;
            TarStillBlockEntity t = helper.getBlockEntity(POT);
            dev.concord.block.FireboxBlockEntity box = helper.getBlockEntity(FIRE);
            seconds[stage[0]]++;
            if (stage[0] == 0) {
                if (t.batch().charge >= barrel && !helper.getBlockState(TAR).isAir()) helper.setBlock(TAR, Blocks.AIR.defaultBlockState());
                if (t.batch().charge >= barrel && !t.charging()) stage[0] = 1;
                return;
            }
            if (!box.lit() && seconds[1] % 30 == 0) box.put(new net.minecraft.world.item.ItemStack(Items.OAK_PLANKS, 64));
            double[] cuts = dev.concord.settlement.TarStills.cuts(level, still);
            int cut = dev.concord.settlement.TarStills.current(t, cuts);
            if (cut != t.runoff()) t.turn(cut);
            if (t.ended(cuts[cuts.length - 1])) stage[0] = 2;
        });
        helper.succeedWhen(() -> {
            TarStillBlockEntity t = helper.getBlockEntity(POT);
            if (stage[0] < 2) {
                helper.fail(String.format("not yet: stage %d (charging %d s, running %d s), charged %.1f kg, left %.1f kg, pot %.0f °C, head %.0f °C, %.1f kW",
                        stage[0], seconds[0], seconds[1], t.batch().charge, t.batch().left(), t.batch().kelvin - 273.15, t.batch().head(), t.heat() / 1000));
            }
            if (watch != null) watch.stop();
            LOG.info("barrel run test: {} kg charged in {} s, run in {} s, {} kg of pitch left", String.format("%.1f", t.batch().charge), seconds[0], seconds[1], String.format("%.1f", t.batch().left()));
            Measured.record("still.barrel.seconds", seconds[0] + seconds[1]);
            // About half a charge is pitch (the boiling curve's end).
            Build.between(helper, "pitch, of the charge", t.batch().left() / t.batch().charge, 0.5, 0.65);
        });
    }

    /**
     * The long two (coal to pitch, a barrel's run: most of an hour of the game each), only run with the
     * load tests (-PstressTest on runGameTestServer; -PstressOnly=tar for these alone), so the everyday
     * run stays short. They're what measures the journal's tar figures. In a client (the tests' world)
     * they're always there to run by name.
     */
    @net.minecraft.gametest.framework.GameTestGenerator
    public static java.util.List<net.minecraft.gametest.framework.TestFunction> longOnes() {
        boolean client = net.neoforged.fml.loading.FMLEnvironment.dist.isClient();
        String only = System.getProperty("concord.stressOnly", "");
        java.util.List<String> which = java.util.Arrays.asList(only.split(","));
        boolean asked = Boolean.getBoolean("concord.stress") && (only.isBlank() || which.contains("tar") || which.contains("pitch"));
        if (!client && !asked) return java.util.List.of();
        String structure = Concord.MODID + ":" + Build.ROOM;
        // -PstressOnly=pitch: coal to pitch alone (the barrel's run is most of the wait).
        if (!client && which.contains("pitch") && !which.contains("tar")) return java.util.List.of(
                new net.minecraft.gametest.framework.TestFunction("stress_tar", "anovenstarisdistilledthrougheverycutdowntopitch", structure, 20 * 60 * 80, 0, true,
                        StillTests::anOvensTarIsDistilledThroughEveryCutDownToPitch));
        return java.util.List.of(
                new net.minecraft.gametest.framework.TestFunction("stress_tar", "anovenstarisdistilledthrougheverycutdowntopitch", structure, 20 * 60 * 80, 0, true,
                        StillTests::anOvensTarIsDistilledThroughEveryCutDownToPitch),
                new net.minecraft.gametest.framework.TestFunction("stress_tar", "abarreloftarisrundowntopitch", structure, 20 * 60 * 600, 0, true,
                        StillTests::aBarrelOfTarIsRunDownToPitch));
    }

    private static void big(GameTestHelper helper, int x, int y, int z, net.minecraft.core.Direction... open) {
        var st = ConcordRegistry.PIPE_LARGE.get().defaultBlockState();
        for (var d : open) st = st.setValue(dev.concord.block.PipeBlock.SIDES.get(d), true);
        helper.setBlock(new BlockPos(x, y, z), st);
    }

    /**
     * The by-product test's oven made one that keeps itself hot (measured 2026-12-11: nine beds done in
     * about 480 s, its walls at 840 °C): two more heating walls in its west wall (a wall to three beds),
     * the first on its own chimney and the other two sharing a second; its gas mains in 100 mm pipe,
     * carried on under the new walls. No gasholder: the warm gas let into the cold wide main as it
     * lights mustn't burst it (it did, on a false 900 kPa, until a gas's step was solved in heat as
     * well as mass: FluidNetwork.leaving).
     */
    private static void heated(GameTestHelper helper) {
        var N = net.minecraft.core.Direction.NORTH; var S = net.minecraft.core.Direction.SOUTH; var E = net.minecraft.core.Direction.EAST;
        var W = net.minecraft.core.Direction.WEST; var U = net.minecraft.core.Direction.UP; var D = net.minecraft.core.Direction.DOWN;
        big(helper, 3, 5, 2, D, N);
        big(helper, 3, 5, 1, S, N);
        big(helper, 3, 5, 0, S, D);
        big(helper, 2, 3, 0, U, D);
        big(helper, 2, 2, 0, U, W);
        big(helper, 1, 2, 0, E, S);
        big(helper, 1, 2, 1, N, S, D);
        big(helper, 1, 1, 1, U, S);
        big(helper, 1, 1, 2, N, S);
        big(helper, 1, 1, 3, N, S, U);
        big(helper, 1, 1, 4, N, U);
        helper.setBlock(new BlockPos(1, 2, 3), ConcordRegistry.HEATING_WALL.get().defaultBlockState());
        helper.setBlock(new BlockPos(1, 2, 4), ConcordRegistry.HEATING_WALL.get().defaultBlockState());
        Build.flue(helper, new BlockPos(0, 2, 2), E, U);
        Build.flue(helper, new BlockPos(0, 2, 3), E, S);
        Build.flue(helper, new BlockPos(0, 2, 4), E, N, U);
        for (int y = 3; y <= 7; y++) Build.flue(helper, new BlockPos(0, y, 4), D, U);
    }
}
