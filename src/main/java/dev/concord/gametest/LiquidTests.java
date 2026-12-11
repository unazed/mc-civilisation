package dev.concord.gametest;

import dev.concord.Concord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Liquids in the world: the blocks, Liquids' networks and the tick, which the pure tests under
 * src/test can't reach. Run with {@code gradlew runGameTestServer} (it starts a server, runs every
 * test and stops; exit 0 is clean), or in the game with {@code /test runall}.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class LiquidTests {
    private LiquidTests() {
    }

    private static final BlockPos TANK = new BlockPos(1, 2, 3);

    /** Four tanks making a 2 × 2 box are one tank: water put in one corner stands level across all four. */
    @GameTest(template = Build.ROOM, timeoutTicks = 200)
    public static void aBoxOfTanksIsOneTank(GameTestHelper helper) {
        BlockPos[] box = {TANK, TANK.east(), TANK.south(), TANK.east().south()};
        Build.tank(helper, box[0], 2000);
        for (int i = 1; i < box.length; i++) Build.tank(helper, box[i], 0);
        var s = helper.getBlockState(TANK);
        if (!s.getValue(dev.concord.block.TankBlock.JOINED.get(Direction.EAST)) || !s.getValue(dev.concord.block.TankBlock.JOINED.get(Direction.SOUTH))
                || s.getValue(dev.concord.block.TankBlock.JOINED.get(Direction.WEST))) helper.fail("the corner tank's sides: " + s);
        helper.runAfterDelay(100, () -> {
            for (BlockPos at : box) Build.between(helper, "a quarter of the box's water", Build.water(helper, at), 495, 505);
            helper.succeed();
        });
    }

    /** A full tank piped through a check valve to an empty one: the valve passes water its own way and none against it. */
    @GameTest(template = Build.ROOM, timeoutTicks = 300)
    public static void aCheckValvePassesWaterOneWay(GameTestHelper helper) {
        for (int z : new int[]{1, 4}) {
            Direction out = z == 1 ? Direction.EAST : Direction.WEST;
            Build.tank(helper, new BlockPos(1, 2, z), 1000);
            Build.pipe(helper, new BlockPos(2, 2, z), Direction.WEST, Direction.EAST);
            helper.setBlock(new BlockPos(3, 2, z), dev.concord.ConcordRegistry.CHECK_VALVE.get().defaultBlockState()
                    .setValue(dev.concord.block.CheckValveBlock.FACING, out));
            Build.pipe(helper, new BlockPos(4, 2, z), Direction.WEST, Direction.EAST);
            Build.tank(helper, new BlockPos(5, 2, z), 0);
        }
        helper.runAfterDelay(200, () -> {
            Build.between(helper, "the tank downstream of a valve turned its way", Build.water(helper, new BlockPos(5, 2, 1)), 20, 520); // ~3 kg/s down 50 mm at a metre's head
            Build.between(helper, "the tank behind a valve turned against it", Build.water(helper, new BlockPos(5, 2, 4)), 0, 1);
            helper.succeed();
        });
    }

    /** Two full tanks each piped through a stop valve to an empty one: through the open valve the water goes, through the shut one none. */
    @GameTest(template = Build.ROOM, timeoutTicks = 300)
    public static void aStopValveShutHoldsTheWater(GameTestHelper helper) {
        for (int z : new int[]{1, 4}) {
            Build.tank(helper, new BlockPos(1, 2, z), 1000);
            Build.pipe(helper, new BlockPos(2, 2, z), Direction.WEST, Direction.EAST);
            helper.setBlock(new BlockPos(3, 2, z), dev.concord.ConcordRegistry.STOP_VALVE.get().defaultBlockState()
                    .setValue(dev.concord.block.StopValveBlock.AXIS, Direction.Axis.X).setValue(dev.concord.block.StopValveBlock.OPEN, z == 1));
            Build.pipe(helper, new BlockPos(4, 2, z), Direction.WEST, Direction.EAST);
            Build.tank(helper, new BlockPos(5, 2, z), 0);
        }
        helper.runAfterDelay(200, () -> {
            Build.between(helper, "the tank past an open valve", Build.water(helper, new BlockPos(5, 2, 1)), 20, 520);
            Build.between(helper, "the tank past a shut valve", Build.water(helper, new BlockPos(5, 2, 4)), 0, 1);
            helper.succeed();
        });
    }

    /**
     * Two barrel stands against chests: one emptying a barrel of water from its chest into an empty
     * tank, one filling an empty barrel from its chest out of a full tank.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 800)
    public static void aBarrelStandFillsAndEmptiesBarrels(GameTestHelper helper) {
        for (int z : new int[]{1, 4}) {
            boolean fill = z == 4;
            Build.tank(helper, new BlockPos(1, 2, z), fill ? 1000 : 0);
            Build.pipe(helper, new BlockPos(2, 2, z), Direction.WEST, Direction.EAST);
            helper.setBlock(new BlockPos(3, 2, z), dev.concord.ConcordRegistry.BARREL_STAND.get().defaultBlockState()
                    .setValue(dev.concord.block.BarrelStandBlock.FACING, Direction.EAST).setValue(dev.concord.block.BarrelStandBlock.FILLING, fill));
            helper.setBlock(new BlockPos(4, 2, z), net.minecraft.world.level.block.Blocks.CHEST);
            var chest = (net.minecraft.world.level.block.entity.ChestBlockEntity) helper.getBlockEntity(new BlockPos(4, 2, z));
            chest.setItem(0, new net.minecraft.world.item.ItemStack(fill ? dev.concord.ConcordRegistry.BARREL.get()
                    : dev.concord.ConcordRegistry.FULL_BARRELS.get("water").get()));
        }
        helper.runAfterDelay(600, () -> {
            var filling = (dev.concord.block.BarrelStandBlockEntity) helper.getBlockEntity(new BlockPos(3, 2, 4));
            var chest = (net.minecraft.world.level.block.entity.ChestBlockEntity) helper.getBlockEntity(new BlockPos(4, 2, 1));
            if (!chest.getItem(0).isEmpty()) helper.fail("the emptying stand left its full barrel in the chest");
            Build.between(helper, "the tank an emptying stand runs into", Build.water(helper, new BlockPos(1, 2, 1)), 20, 150);
            var full = (net.minecraft.world.level.block.entity.ChestBlockEntity) helper.getBlockEntity(new BlockPos(4, 2, 4));
            boolean filled = full.getItem(0).is(dev.concord.ConcordRegistry.FULL_BARRELS.get("water").get());
            if (!filled && !filling.hasBarrel()) helper.fail("the filling stand took no empty barrel");
            if (!filled) Build.between(helper, "the filling stand's barrel (kg)", filling.kg(), 20, 150);
            String l = "filling: " + (filled ? "a full barrel back in the chest" : Math.round(filling.kg()) + " kg") + "; emptying: tank "
                    + Math.round(Build.water(helper, new BlockPos(1, 2, 1))) + " kg";
            helper.getLevel().getServer().sendSystemMessage(net.minecraft.network.chat.Component.literal("barrel stands, 30 s: " + l));
            helper.succeed();
        });
    }

    /** A full tank with a pipe on it that's open only toward the tank: nothing leaves. */
    @GameTest(template = Build.ROOM, timeoutTicks = 200)
    public static void aCappedPipeHoldsItsWater(GameTestHelper helper) {
        Build.tank(helper, TANK, 1000);
        Build.pipe(helper, TANK.east(), Direction.WEST);
        helper.runAfterDelay(100, () -> {
            Build.between(helper, "the tank's water", Build.water(helper, TANK), 995, 1000);
            helper.succeed();
        });
    }

    /** The same pipe with its far side opened: an open end, and the tank runs out through it. */
    @GameTest(template = Build.ROOM, timeoutTicks = 300)
    public static void anOpenEndSpills(GameTestHelper helper) {
        Build.tank(helper, TANK, 1000);
        Build.pipe(helper, TANK.east(), Direction.WEST, Direction.EAST);
        helper.runAfterDelay(200, () -> {
            Build.between(helper, "the tank's water", Build.water(helper, TANK), 400, 990);
            helper.succeed();
        });
    }

    /** A full tank up high piped down to an empty one: the water goes down, and all of it is still there. */
    @GameTest(template = Build.ROOM, timeoutTicks = 400)
    public static void aHighTankFillsALowOne(GameTestHelper helper) {
        BlockPos high = new BlockPos(1, 6, 3), low = new BlockPos(1, 2, 3);
        Build.tank(helper, high, 1000);
        Build.tank(helper, low, 0);
        Build.pipe(helper, high.east(), Direction.WEST, Direction.DOWN);
        for (int y = 5; y >= 3; y--) Build.pipe(helper, new BlockPos(2, y, 3), Direction.UP, Direction.DOWN);
        Build.pipe(helper, low.east(), Direction.UP, Direction.WEST);
        helper.runAfterDelay(300, () -> {
            double up = Build.water(helper, high), down = Build.water(helper, low);
            Build.between(helper, "the low tank's water", down, 50, 1000);
            // What's in the pipes isn't in either tank: a few kilograms.
            Build.between(helper, "the water in both tanks", up + down, 985, 1001);
            helper.succeed();
        });
    }

    /**
     * Two bores of pipe meet only through a reducer. A full tank up high piped down to an empty one, twice:
     * a 50 mm pipe set straight onto a 100 mm main passes nothing (and spills nothing); with a reducer
     * between them the water goes down.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 400)
    public static void twoBoresMeetOnlyThroughAReducer(GameTestHelper helper) {
        for (int z : new int[]{1, 5}) {
            BlockPos high = new BlockPos(1, 6, z), low = new BlockPos(1, 2, z);
            Build.tank(helper, high, 1000);
            Build.tank(helper, low, 0);
            Build.pipe(helper, high.east(), Direction.WEST, Direction.DOWN);
            Build.pipe(helper, new BlockPos(2, 5, z), Direction.UP, Direction.DOWN);
            BlockState between = (z == 1 ? dev.concord.ConcordRegistry.PIPE_MEDIUM : dev.concord.ConcordRegistry.PIPE_REDUCER).get().defaultBlockState();
            helper.setBlock(new BlockPos(2, 4, z), between.setValue(dev.concord.block.PipeBlock.SIDES.get(Direction.UP), true)
                    .setValue(dev.concord.block.PipeBlock.SIDES.get(Direction.DOWN), true));
            BlockState main = dev.concord.ConcordRegistry.PIPE_LARGE.get().defaultBlockState();
            helper.setBlock(new BlockPos(2, 3, z), main.setValue(dev.concord.block.PipeBlock.SIDES.get(Direction.UP), true)
                    .setValue(dev.concord.block.PipeBlock.SIDES.get(Direction.DOWN), true));
            helper.setBlock(low.east(), main.setValue(dev.concord.block.PipeBlock.SIDES.get(Direction.UP), true)
                    .setValue(dev.concord.block.PipeBlock.SIDES.get(Direction.WEST), true));
        }
        helper.runAfterDelay(300, () -> {
            Build.between(helper, "the low tank's water past a bare join of 50 and 100 mm", Build.water(helper, new BlockPos(1, 2, 1)), 0, 0.001);
            Build.between(helper, "the high tank's water over a bare join", Build.water(helper, new BlockPos(1, 6, 1)), 985, 1001);
            Build.between(helper, "the low tank's water past a reducer", Build.water(helper, new BlockPos(1, 2, 5)), 50, 1000);
            helper.succeed();
        });
    }

    private static final BlockPos LEFT = new BlockPos(1, 2, 3), RIGHT = new BlockPos(5, 2, 3);

    /**
     * Two networks side by side, a full tank and an empty one each with a capped pipe on it: nothing
     * crosses. A pipe laid between them, the caps opened to it, makes them one, and the water goes over.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 500)
    public static void aPipeLaidBetweenTwoNetworksJoinsThem(GameTestHelper helper) {
        Build.tank(helper, LEFT, 1000);
        Build.tank(helper, RIGHT, 0);
        Build.pipe(helper, LEFT.east(), Direction.WEST);
        Build.pipe(helper, RIGHT.west(), Direction.EAST);
        helper.runAfterDelay(60, () -> {
            Build.between(helper, "the empty tank's water before the pipe's laid", Build.water(helper, RIGHT), 0, 0.5);
            Build.pipe(helper, LEFT.east(), Direction.WEST, Direction.EAST);
            Build.pipe(helper, RIGHT.west(), Direction.WEST, Direction.EAST);
            Build.pipe(helper, LEFT.east(2), Direction.WEST, Direction.EAST);
        });
        helper.runAfterDelay(360, () -> {
            double left = Build.water(helper, LEFT), right = Build.water(helper, RIGHT);
            Build.between(helper, "the empty tank's water once they're joined", right, 50, 1000);
            Build.between(helper, "the water in both tanks", left + right, 985, 1001);
            helper.succeed();
        });
    }

    /**
     * One network, a full tank piped to an empty one, split by the wrench shutting the pipe between
     * them: the water that went over stays, and no more follows.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 500)
    public static void aNetworkShutInTwoStopsFlowing(GameTestHelper helper) {
        Build.tank(helper, LEFT, 1000);
        Build.tank(helper, RIGHT, 0);
        for (int x = 1; x <= 3; x++) Build.pipe(helper, LEFT.east(x), Direction.WEST, Direction.EAST);
        double[] then = new double[1];
        helper.runAfterDelay(100, () -> {
            BlockPos at = helper.absolutePos(LEFT.east());
            var state = helper.getLevel().getBlockState(at);
            ((dev.concord.block.PipeBlock) state.getBlock()).turn(helper.getLevel(), at, state, Direction.EAST, null);
        });
        helper.runAfterDelay(160, () -> {
            then[0] = Build.water(helper, RIGHT);
            Build.between(helper, "the water that went over before it was shut", then[0], 5, 990);
        });
        helper.runAfterDelay(300, () -> {
            double right = Build.water(helper, RIGHT);
            Build.between(helper, "the water that came over after it was shut (kg)", right - then[0], -2, 2);
            Build.between(helper, "the water in both tanks", Build.water(helper, LEFT) + right, 985, 1001);
            helper.succeed();
        });
    }

    /** A kneading trough beside a tank draws its water from it: the tank goes down by what the dough took. */
    @GameTest(template = Build.ROOM, timeoutTicks = 1200)
    public static void aKneadingTroughDrawsItsWaterFromATank(GameTestHelper helper) {
        BlockPos tank = new BlockPos(2, 1, 3), trough = new BlockPos(3, 1, 3);
        Build.tank(helper, tank, 1000);
        helper.setBlock(trough, dev.concord.ConcordRegistry.KNEADING_TROUGH.get().defaultBlockState());
        dev.concord.block.KneadingTroughBlockEntity t = helper.getBlockEntity(trough);
        t.put(new net.minecraft.world.item.ItemStack(dev.concord.ConcordRegistry.FLOUR.get(), 48));
        helper.onEachTick(() -> t.tend("somebody")); // stood at its open screen, as MachineMenu says each tick
        helper.runAfterDelay(1100, () -> {
            int dough = t.holds().getOrDefault("concord:dough", 0);
            double left = Build.water(helper, tank);
            if (dough < 4) helper.fail("only " + dough + " dough kneaded");
            // Half a litre a batch, and what the trough keeps in hand (up to 4 L).
            Build.between(helper, "water drawn (L) for " + dough + " dough", 1000 - left, dough * 0.5 - 0.1, dough * 0.5 + 4.1);
            helper.succeed();
        });
    }

    /**
     * A gasholder of two blocks on a gas main, a source pushing 50 g/s at one end and a burner's worth
     * (10 g/s) drawn at the other: it takes what the main has to spare; the source shut off, it turns
     * and keeps the draw fed from what it holds. The gas carries a fifth tar: the holder holds it as
     * it came, and the main still carries it once the holder's turned (which builds the main again).
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 1300)
    public static void aGasholderTakesGasFromAMainAndGivesItBack(GameTestHelper helper) {
        BlockPos source = new BlockPos(1, 2, 2), holder = new BlockPos(3, 3, 2), sink = new BlockPos(5, 2, 2);
        helper.setBlock(source, dev.concord.ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        ((dev.concord.block.FeedBlockEntity) helper.getBlockEntity(source)).set("coal_gas", 0.05, 2500, 15);
        ((dev.concord.block.FeedBlockEntity) helper.getBlockEntity(source)).carry("tar", 0.2);
        int tar = dev.concord.sim.flows.Fluid.COAL_GAS.share("tar");
        Build.pipe(helper, new BlockPos(2, 2, 2), Direction.WEST, Direction.EAST);
        Build.pipe(helper, new BlockPos(3, 2, 2), Direction.WEST, Direction.EAST, Direction.UP);
        Build.pipe(helper, new BlockPos(4, 2, 2), Direction.WEST, Direction.EAST);
        helper.setBlock(sink, dev.concord.ConcordRegistry.LIQUID_SINK.get().defaultBlockState());
        ((dev.concord.block.FeedBlockEntity) helper.getBlockEntity(sink)).set("coal_gas", 0.01, 0, 15);
        helper.setBlock(holder, dev.concord.ConcordRegistry.GASHOLDER.get().defaultBlockState());
        helper.setBlock(holder.above(), dev.concord.ConcordRegistry.GASHOLDER.get().defaultBlockState());
        double[] seen = new double[2];
        helper.runAfterDelay(400, () -> {
            var h = dev.concord.liquid.Gasholders.of(helper.getLevel(), helper.absolutePos(holder));
            seen[0] = h == null ? -1 : h.kg();
            if (h != null) Build.between(helper, "the tar share of the gas it holds", h.held().share(tar), 0.17, 0.21);
            ((dev.concord.block.FeedBlockEntity) helper.getBlockEntity(source)).set("coal_gas", 0, 2500, 15);
        });
        helper.runAfterDelay(1000, () -> {
            var h = dev.concord.liquid.Gasholders.of(helper.getLevel(), helper.absolutePos(holder));
            seen[1] = h == null ? -1 : h.kg();
            org.slf4j.LoggerFactory.getLogger("concord.gametest").info("gasholder test: {} kg after 20 s on the main, {} kg 30 s after its source shut ({} of {} held, giving {})",
                    String.format("%.2f", seen[0]), String.format("%.2f", seen[1]), String.format("%.2f", h.kg()), String.format("%.1f", h.holds()), h.giving());
            Build.between(helper, "gas it took in 20 s (kg)", seen[0], 0.4, 0.85);
            Build.between(helper, "gas it gave back in 30 s (kg)", seen[0] - seen[1], 0.15, 0.32);
            var main = dev.concord.liquid.LiquidStores.at(helper.getLevel(), helper.absolutePos(new BlockPos(3, 2, 2)));
            Build.between(helper, "the tar share in the main once it's fed by the holder", main == null ? -1 : main.share(tar), 0.17, 0.21);
            helper.succeed();
        });
    }

    /** A kneading trough with a pipe run to it from a tank it doesn't touch fills by the pipe: it kneads, and the tank goes down. */
    @GameTest(template = Build.ROOM, timeoutTicks = 1200)
    public static void aKneadingTroughFillsFromAPipe(GameTestHelper helper) {
        BlockPos tank = new BlockPos(1, 2, 3), trough = new BlockPos(3, 1, 3);
        Build.tank(helper, tank, 1000);
        Build.pipe(helper, new BlockPos(2, 2, 3), Direction.WEST, Direction.EAST);
        Build.pipe(helper, new BlockPos(3, 2, 3), Direction.WEST, Direction.DOWN);
        helper.setBlock(trough, dev.concord.ConcordRegistry.KNEADING_TROUGH.get().defaultBlockState());
        dev.concord.block.KneadingTroughBlockEntity t = helper.getBlockEntity(trough);
        t.put(new net.minecraft.world.item.ItemStack(dev.concord.ConcordRegistry.FLOUR.get(), 48));
        helper.onEachTick(() -> t.tend("somebody")); // stood at its open screen, as MachineMenu says each tick
        helper.runAfterDelay(1100, () -> {
            int dough = t.holds().getOrDefault("concord:dough", 0);
            if (dough < 4) helper.fail("only " + dough + " dough kneaded");
            Build.between(helper, "water piped (L) for " + dough + " dough", 1000 - Build.water(helper, tank), dough * 0.5 - 0.1, dough * 0.5 + 4.1);
            helper.succeed();
        });
    }

    /**
     * A washing table beside a tank, worked by hand, washes crushed cassiterite: four concentrates in five, a
     * wolframite in twenty, 5 L an ore, which runs off silty into the tank at its low end, as warm as it went in
     * (a parcel keeps what's true of it across each crossing).
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 1300)
    public static void aWashingTableWashesOreWithWaterFromATank(GameTestHelper helper) {
        BlockPos tank = new BlockPos(2, 1, 3), table = new BlockPos(3, 1, 3), sump = new BlockPos(3, 1, 2);
        Build.tank(helper, tank, 1000);
        Build.tank(helper, sump, 0);
        ((dev.concord.block.TankBlockEntity) helper.getBlockEntity(tank)).hold("water", 1000, 350, new double[dev.concord.liquid.Fluids.get("water").shares()]);
        dev.concord.liquid.Liquids.changed(helper.getLevel(), helper.absolutePos(tank));
        helper.setBlock(table, dev.concord.ConcordRegistry.WASHING_TABLE.get().defaultBlockState()); // facing north: its low end
        dev.concord.block.WashingTableBlockEntity t = helper.getBlockEntity(table);
        t.put(new net.minecraft.world.item.ItemStack(dev.concord.ConcordRegistry.CRUSHED.get("crushed_cassiterite").get(), 20));
        helper.onEachTick(() -> t.tend("somebody")); // stood at its open screen, as MachineMenu says each tick
        helper.runAfterDelay(1200, () -> {
            var holds = t.holds();
            helper.assertTrue(holds.getOrDefault("concord:crushed_cassiterite", 0) == 0, "ore left: " + holds);
            helper.assertTrue(holds.getOrDefault("concord:tin_concentrate", 0) == 16, "concentrate: " + holds);
            helper.assertTrue(holds.getOrDefault("concord:wolframite", 0) == 1, "wolframite: " + holds);
            // 5 L a batch, and what the table keeps in hand (up to 20 L).
            Build.between(helper, "water drawn (L)", 1000 - Build.water(helper, tank), 99.9, 120.1);
            Build.between(helper, "tailings in the sump (L)", Build.water(helper, sump), 99, 100.1);
            var water = dev.concord.liquid.Fluids.get("water");
            double silt = ((dev.concord.block.TankBlockEntity) helper.getBlockEntity(sump)).shares()[water.share("silt")];
            // 5% as it leaves the table, settling in the sump as it stands.
            Build.between(helper, "silt in the sump", silt, 0.001, 0.05);
            // 77 °C in the tank: the sump's is well over the outside's 15, less what the open table and the tanks lost.
            Build.between(helper, "the sump's water (K)", ((dev.concord.block.TankBlockEntity) helper.getBlockEntity(sump)).kelvin(), 320, 350);
            helper.succeed();
        });
    }

    /** The sky tests' weather: noon, raining (a still works at a fifth under cloud). Set for their batch alone. */
    @net.minecraft.gametest.framework.BeforeBatch(batch = "sky")
    public static void rain(net.minecraft.server.level.ServerLevel level) {
        level.setDayTime(6000);
        level.setWeatherParameters(0, 6000, true, false);
    }

    @net.minecraft.gametest.framework.AfterBatch(batch = "sky")
    public static void clear(net.minecraft.server.level.ServerLevel level) {
        level.setWeatherParameters(6000, 0, false, false);
    }

    /** Under rain a tank set open fills by what falls on its top; one left shut beside it stays empty. (Open to the sky: a test's room is otherwise roofed with barriers, which keep rain off.) */
    @GameTest(template = Build.ROOM, batch = "sky", skyAccess = true, timeoutTicks = 800)
    public static void anOpenTankCatchesTheRain(GameTestHelper helper) {
        BlockPos open = new BlockPos(1, 1, 1), shut = new BlockPos(5, 1, 5);
        Build.tank(helper, open, 0);
        Build.tank(helper, shut, 0);
        ((dev.concord.block.TankBlockEntity) helper.getBlockEntity(open)).overflows(true);
        dev.concord.liquid.Liquids.changed(helper.getLevel(), helper.absolutePos(open));
        helper.runAfterDelay(700, () -> {
            // 50 g a second a square metre where the rainfall is 1, over half a minute of it.
            Build.between(helper, "rain caught (kg)", Build.water(helper, open), 0.05, 2);
            Build.between(helper, "rain in the shut tank (kg)", Build.water(helper, shut), 0, 0);
            helper.succeed();
        });
    }

    /** A solar still between a tank of sea water and an empty one under it: its pan fills, salt and all, and fresh water drips below. */
    @GameTest(template = Build.ROOM, batch = "sky", skyAccess = true, timeoutTicks = 800)
    public static void aSolarStillGivesFreshWaterFromSeaWater(GameTestHelper helper) {
        BlockPos sea = new BlockPos(2, 2, 3), still = new BlockPos(3, 2, 3), fresh = new BlockPos(3, 1, 3);
        Build.tank(helper, fresh, 0);
        Build.tank(helper, sea, 0);
        var water = dev.concord.liquid.Fluids.get("water");
        double[] salty = new double[water.shares()];
        salty[water.share("salt")] = 0.035;
        ((dev.concord.block.TankBlockEntity) helper.getBlockEntity(sea)).hold("water", 500, 288.15, salty);
        dev.concord.liquid.Liquids.changed(helper.getLevel(), helper.absolutePos(sea));
        helper.setBlock(still, dev.concord.ConcordRegistry.SOLAR_STILL.get().defaultBlockState());
        helper.runAfterDelay(700, () -> {
            dev.concord.block.SolarStillBlockEntity s = helper.getBlockEntity(still);
            Build.between(helper, "sea water drawn (kg)", 500 - Build.water(helper, sea), 19, 23);
            Build.between(helper, "salt in the pan (kg)", s.pan().salt() + s.pan().crust(), 0.6, 0.8);
            double given = Build.water(helper, fresh);
            Build.between(helper, "fresh water given (kg)", given, 0.05, 3);
            double[] carried = ((dev.concord.block.TankBlockEntity) helper.getBlockEntity(fresh)).shares();
            Build.between(helper, "salt in the fresh water", carried[water.share("salt")], 0, 0);
            helper.succeed();
        });
    }
}
