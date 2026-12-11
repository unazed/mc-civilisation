package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordConfig;
import dev.concord.ConcordRegistry;
import dev.concord.TickSchedule;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.entity.ConcordVillager;
import dev.concord.network.Allocation;
import dev.concord.room.Box;
import dev.concord.room.RoomScanner;
import dev.concord.settlement.Access;
import dev.concord.settlement.Farms;
import dev.concord.settlement.Forests;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Villagers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Load tests, only run when asked (-PstressTest on runGameTestServer): a thousand villagers, as one
 * settlement and as ten of a hundred, left for some days (-PstressDays, 3) with nothing else built,
 * like the colony test. Each day logs ("stress test ...") the head count, the bodies, the time a
 * tick took (mean, 99th percentile, worst, ticks over 50 ms) and each TickSchedule step's share and worst run.
 * Fails if the mean tick over the run passes the budget (-PstressBudget, 10 ms). Each is a batch of
 * its own, so it's timed alone. The ten are founded as the game founds them: a capital, then each
 * other with settlers moved from it; they stand well apart so their claims don't meet. With
 * -PstressSpark (and spark in run/gametest/mods) each is profiled by spark, saved to a file.
 * <p>
 * The third, rough ground: one settlement on {@link Terrain} (-PstressSeed, else a random one,
 * logged), the body cap raised to -PstressBodies (64) and every villager a body, each put down on
 * a random cell of the claim, an eighth of them in a pit or on a mesa. Some walk straight home,
 * some have far to go or a long way round, some can't. Fails as well if any that started where
 * they couldn't walk to the Town Hall still can't at the end (the stranded rescue should have
 * brought them).
 * <p>
 * The fourth, at work (`stress_works`): one settlement of -PstressBodies, every one a body, on flat
 * ground with the work that walks most built round its Town Hall and left to the job allocation:
 * a stockpile stocked with bread, seed, saplings, logs and wheat; three farms of half-ripe wheat; two
 * forester's lodges in a dense oak wood (every other crown hanging low enough to walk into); three
 * charcoal clamps stacked and earthed; a workshop with a quern; and a steam plant: a boiler of 18 m³
 * on a 3 × 3 grate of coal fires, fed water from a creative source, its steam piped to an engine,
 * a second engine on creative steam, and a condenser on creative steam and cooling water. What the colony test leaves out
 * (it has nothing built) and what has cost the most in play: a regression there shows here.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class StressTests {
    private StressTests() {
    }

    /**
     * Ticks a day in which one thing of the mod's may take over 10 ms by itself (TickWatch.ours). After the
     * profiling of December 2026 a day has none to two (a day's close with a thousand villagers, a first sitting);
     * more than this and something has started doing a second's work in a tick again.
     */
    private static final int OURS_A_DAY = 4;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");
    private static final int DAY = 24000, PEOPLE = 1000, SETTLEMENTS = 10;
    private static final BlockPos HALL = new BlockPos(3, 1, 3);
    /** How far from the test the ten start (clear of the other tests' places), along x. */
    private static final int AWAY = 1024;

    @GameTestGenerator
    public static List<TestFunction> stress() {
        if (!Boolean.getBoolean("concord.stress")) return List.of();
        int days = Math.max(1, Integer.getInteger("concord.stressDays", 3));
        double budget = Double.parseDouble(System.getProperty("concord.stressBudget", "10"));
        String structure = Concord.MODID + ":" + Build.ROOM;
        int ticks = DAY * days + 400;
        String seedText = System.getProperty("concord.stressSeed", "");
        long seed = seedText.isBlank() ? new Random().nextLong() : Long.parseLong(seedText.trim());
        int bodies = Math.max(1, Integer.getInteger("concord.stressBodies", 64));
        // -PstressOnly=works,rough: only those (by the end of the batch name), else all four.
        Set<String> only = new HashSet<>();
        for (String s : System.getProperty("concord.stressOnly", "").split(",")) if (!s.isBlank()) only.add("stress_" + s.trim());
        return all(days, budget, structure, ticks, seed, bodies).stream().filter(t -> only.isEmpty() || only.contains(t.batchName())).toList();
    }

    private static List<TestFunction> all(int days, double budget, String structure, int ticks, long seed, int bodies) {
        return List.of(
                new TestFunction("stress_one", "stresstests.onesettlementofathousand", structure, ticks, 0, true,
                        h -> run(h, "one of " + PEOPLE, List.of(h.absolutePos(HALL)), PEOPLE, days, budget, null)),
                new TestFunction("stress_ten", "stresstests.tensettlementsofahundred", structure, ticks, 0, true,
                        h -> run(h, SETTLEMENTS + " of " + PEOPLE / SETTLEMENTS, apart(h), PEOPLE / SETTLEMENTS, days, budget, null)),
                new TestFunction("stress_rough", "stresstests.roughground", structure, ticks, 0, true,
                        h -> run(h, "rough ground", List.of(h.absolutePos(HALL).offset(0, 0, AWAY)), bodies, days, budget,
                                new Rough(seed, bodies))),
                new TestFunction("stress_works", "stresstests.atwork", structure, ticks, 0, true,
                        h -> run(h, "at work", List.of(chunkMiddle(h.absolutePos(HALL).offset(0, 0, -AWAY))), bodies, days, budget,
                                new Rough(0, bodies), true)));
    }

    // ---- the works site (stress_works) ----

    /** How far the works site reaches from its Town Hall, which stands mid-chunk so all of it is on the claim (radius 1: 24 each way). */
    private static final int SITE = 23;

    /** The same place, moved to the middle of its chunk. */
    private static BlockPos chunkMiddle(BlockPos p) {
        return new BlockPos((p.getX() & ~15) + 8, p.getY(), (p.getZ() & ~15) + 8);
    }

    /** The ground over the site made flat and bare (dirt under grass at the Town Hall's floor, air over it), whatever a run before left. */
    private static void flatten(ServerLevel level, BlockPos hall) {
        int g = hall.getY() - 1;
        BlockState air = Blocks.AIR.defaultBlockState(), grass = Blocks.GRASS_BLOCK.defaultBlockState(), dirt = Blocks.DIRT.defaultBlockState();
        for (int x = -SITE; x <= SITE; x++) for (int z = -SITE; z <= SITE; z++) {
            BlockPos c = new BlockPos(hall.getX() + x, g, hall.getZ() + z);
            for (int y = 8; y >= 1; y--) level.setBlock(c.above(y), air, 2);
            level.setBlock(c, grass, 2);
            level.setBlock(c.below(), dirt, 2);
        }
    }

    /** A plank box 7 × 7 and three high inside, centred on c (on the floor), its door in the north wall. */
    private static void shell(ServerLevel level, BlockPos c) {
        BlockPos o = c.offset(-3, -1, -3);
        for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) for (int y = 0; y <= 4; y++) {
            boolean shell = y == 0 || y == 4 || x == 0 || x == 6 || z == 0 || z == 6;
            level.setBlock(o.offset(x, y, z), shell ? Blocks.OAK_PLANKS.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
        }
        level.setBlock(o.offset(3, 1, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), 2);
        level.setBlock(o.offset(3, 2, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 2);
    }

    /** A controller set down by the chief, as a player places one (its own setPlacedBy runs). */
    private static void place(ServerLevel level, ServerPlayer chief, BlockPos at, Block block) {
        level.setBlock(at, block.defaultBlockState(), 3);
        block.setPlacedBy(level, at, level.getBlockState(at), chief, new ItemStack(block.asItem()));
    }

    /** Fills a barrel with an item, a stack a slot. */
    private static void fill(ServerLevel level, BlockPos barrel, Item item, int count) {
        if (!(level.getBlockEntity(barrel) instanceof Container c)) return;
        for (int i = 0; i < c.getContainerSize() && count > 0; i++) {
            int n = Math.min(count, item.getDefaultMaxStackSize());
            c.setItem(i, new ItemStack(item, n));
            count -= n;
        }
        c.setChanged();
    }

    private static Box box(BlockPos a, BlockPos b) {
        return Box.of(a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ());
    }

    /**
     * Builds the works round a founded Town Hall (absolute, mid-chunk) and places their controllers
     * as the chief: the site is flattened before the Town Hall's house goes up. Logs what was built.
     */
    private static String works(ServerLevel level, ConcordData data, String dim, ServerPlayer chief, BlockPos hall) {
        int g = hall.getY() - 1;
        BlockPos floor = new BlockPos(hall.getX(), hall.getY(), hall.getZ());

        // The stockpile: a house east of the Town Hall, barrels down both inner walls.
        BlockPos store = floor.offset(10, 0, 0);
        shell(level, store);
        place(level, chief, store.offset(0, 0, 2), ConcordRegistry.STOCKPILE.get());
        List<BlockPos> barrels = new ArrayList<>();
        for (int z = -2; z <= 2; z++) {
            barrels.add(store.offset(-2, 0, z));
            barrels.add(store.offset(2, 0, z));
        }
        for (BlockPos b : barrels) level.setBlock(b, Blocks.BARREL.defaultBlockState(), 3);
        Item[] goods = {Items.BREAD, Items.BREAD, Items.BREAD, Items.WHEAT_SEEDS, Items.OAK_SAPLING, Items.OAK_LOG, Items.OAK_LOG, Items.WHEAT};
        for (int i = 0; i < goods.length; i++) fill(level, barrels.get(i), goods[i], goods[i] == Items.BREAD ? 27 * 64 : 256);

        // The workshop: a house south of the Town Hall with a quern.
        BlockPos shop = floor.offset(0, 0, 10);
        shell(level, shop);
        place(level, chief, shop.offset(-1, 0, 1), ConcordRegistry.WORKSHOP.get());
        level.setBlock(shop.offset(1, 0, 1), ConcordRegistry.QUERN.get().defaultBlockState(), 3);

        // Three farms west: fields of 7 × 7 round a water block, half the wheat ripe, the controller east of each.
        int plots = 0;
        for (int f = 0; f < 3; f++) {
            BlockPos mid = new BlockPos(hall.getX() - 17, g, hall.getZ() - 17 + f * 10);
            for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
                BlockPos p = mid.offset(x, 0, z);
                if (x == 0 && z == 0) {
                    level.setBlock(p, Blocks.WATER.defaultBlockState(), 3);
                    continue;
                }
                level.setBlock(p, Blocks.FARMLAND.defaultBlockState(), 2);
                level.setBlock(p.above(), ((CropBlock) Blocks.WHEAT).getStateForAge((x + z) % 2 == 0 ? 7 : 3), 2);
                plots++;
            }
            BlockPos farm = mid.offset(5, 1, 0);
            place(level, chief, farm, ConcordRegistry.FARM.get());
            data.setMarks(dim, farm, List.of(box(mid.offset(-3, 0, -3), mid.offset(3, 0, 3))));
            Farms.forget(level, farm);
        }

        // Two forester's lodges east, north and south, each by a wood of fifteen stands (every third block
        // from the lodge): two in three with a grown oak, every other one's crown down to two blocks over the ground.
        int trees = 0;
        for (int side = -1; side <= 1; side += 2) {
            BlockPos lodge = floor.offset(5, 0, 15 * side);
            place(level, chief, lodge, ConcordRegistry.FORESTER_LODGE.get());
            int n = 0;
            for (int i = 1; i <= 5; i++) for (int j = -1; j <= 1; j++) {
                BlockPos stand = new BlockPos(lodge.getX() + 3 * i, g, lodge.getZ() + 3 * j);
                level.setBlock(stand, Blocks.DIRT.defaultBlockState(), 2);
                if (n++ % 3 == 2) continue;
                int low = trees++ % 2 == 0 ? 1 : 2;
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int h = low; h <= 4; h++) {
                    if (h == 4 && (Math.abs(dx) > 1 || Math.abs(dz) > 1)) continue;
                    BlockPos c = stand.offset(dx, 1 + h, dz);
                    if (level.getBlockState(c).isAir()) level.setBlock(c, Blocks.OAK_LEAVES.defaultBlockState(), 3);
                }
                for (int h = 0; h < 4; h++) level.setBlock(stand.above(1 + h), Blocks.OAK_LOG.defaultBlockState(), 3);
            }
            data.setMarks(dim, lodge, List.of(box(new BlockPos(lodge.getX() + 3, g, lodge.getZ() - 3),
                    new BlockPos(lodge.getX() + 15, g, lodge.getZ() + 3))));
            Forests.forget(level, lodge);
        }

        // Three charcoal clamps south-west: eight logs round the stake, earthed over, the flue left open.
        for (int k = 0; k < 3; k++) {
            BlockPos stake = floor.offset(-8 - 6 * k, 0, 17);
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                int far = Math.max(Math.abs(dx), Math.abs(dz));
                if (far == 1) {
                    level.setBlock(stake.offset(dx, 0, dz), Blocks.OAK_LOG.defaultBlockState(), 3);
                    level.setBlock(stake.offset(dx, 1, dz), Blocks.DIRT.defaultBlockState(), 3);
                } else if (far == 2 && Math.min(Math.abs(dx), Math.abs(dz)) <= 1) {
                    level.setBlock(stake.offset(dx, 0, dz), Blocks.DIRT.defaultBlockState(), 3);
                }
            }
            place(level, chief, stake, ConcordRegistry.CLAMP_STAKE.get());
        }
        steam(level, floor);
        return "built a stockpile, a workshop with a quern, 3 farms of " + plots + " plots, 2 lodges with " + trees
                + " oaks on 30 stands, 3 clamps, and a boiler driving an engine, an engine and a condenser on creative steam";
    }

    /**
     * The boiler's drum given 4 t of water at 150 °C once its shape is found: its open grate's 400 kW
     * would take days of game time to raise steam in 4 t from cold, and the test is of running, not of getting there.
     */
    private static void preheat(ServerLevel level, BlockPos floor) {
        if (!(level.getBlockEntity(floor.offset(-8, 2, -12)) instanceof dev.concord.steam.BoilerBlockEntity b) || !b.formed()) return;
        var d = b.drum();
        d.fill(4000, 273.15 + 100);
        d.heat += (4000 * dev.concord.sim.flows.Boiler.WATER_HEAT + d.metal) * 50;
        d.settle();
    }

    /** The woods by the lodges, for the day's log: the stands with a tree, a sapling, or nothing on them. */
    private static String wood(ServerLevel level, BlockPos floor) {
        int trees = 0, saplings = 0, bare = 0;
        for (int side = -1; side <= 1; side += 2) {
            BlockPos lodge = floor.offset(5, 0, 15 * side);
            for (int i = 1; i <= 5; i++) for (int j = -1; j <= 1; j++) {
                switch (Forests.holds(level, new BlockPos(lodge.getX() + 3 * i, floor.getY() - 1, lodge.getZ() + 3 * j))) {
                    case TREE -> trees++;
                    case SAPLING -> saplings++;
                    default -> bare++;
                }
            }
        }
        return "woods " + trees + " trees, " + saplings + " saplings, " + bare + " bare";
    }

    /** How the steam plant is doing, for the day's log: the boiler's state, both engines' speeds, the condenser's vacuum. */
    private static String plant(ServerLevel level, BlockPos floor) {
        BlockPos o = floor.offset(-8, 1, -14), bed = floor.offset(-2, 0, -20), shell = floor.offset(4, 1, -22);
        StringBuilder sb = new StringBuilder();
        if (level.getBlockEntity(o.offset(0, 1, 2)) instanceof dev.concord.steam.BoilerBlockEntity b) {
            sb.append(b.formed() ? String.format(Locale.ROOT, "boiler %.0f kPa gauge, %.0f kg, %.0f °C, fire %.0f kW",
                    b.drum().gauge() / 1000, b.drum().mass, b.drum().kelvin() - 273.15, b.heatTaken() / 1000)
                    : "boiler not formed: " + (b.shape() == null ? "no shape" : b.shape().problems()));
        } else sb.append("no boiler");
        for (BlockPos e : List.of(o.offset(-2, -1, 3), bed)) {
            var engine = dev.concord.steam.Engines.at(level, e);
            var n = dev.concord.power.Power.networkAt(level, e);
            sb.append(engine == null || !engine.shape.formed() ? "; an engine not formed"
                    : String.format(Locale.ROOT, "; engine %.0f rpm, %.0f kg/h steam", n == null ? 0 : Math.abs(n.speed(e.asLong())) * 60 / (2 * Math.PI),
                    engine.steam * 3600));
        }
        var u = dev.concord.steam.Condensers.at(level, shell);
        sb.append(u == null || !u.shape.formed() ? "; condenser not formed"
                : String.format(Locale.ROOT, "; condenser %.0f kPa vacuum, %.0f kg/h condensed",
                (dev.concord.sim.flows.Fluid.ATMOSPHERE - u.state.pascals) / 1000, u.condensed * 3600));
        return sb.toString();
    }

    /** A 50 mm pipe open on these sides (absolute). */
    private static void pipe(ServerLevel level, BlockPos at, Direction... open) {
        BlockState s = ConcordRegistry.PIPE_MEDIUM.get().defaultBlockState();
        for (Direction d : open) s = s.setValue(dev.concord.block.PipeBlock.SIDES.get(d), true);
        level.setBlock(at, s, 3);
    }

    /** A creative liquid source giving this (kg/s, Pa, °C). */
    private static void source(ServerLevel level, BlockPos at, String fluid, double rate, double pascals, double celsius) {
        level.setBlock(at, ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState(), 3);
        if (level.getBlockEntity(at) instanceof dev.concord.block.FeedBlockEntity f) f.set(fluid, rate, pascals, celsius);
    }

    /** Two engine beds along x from bed (west), a small cylinder on each and a governor on the first, a flywheel and a shaft east of them. */
    private static void engine(ServerLevel level, BlockPos bed) {
        for (int i = 0; i < 2; i++) {
            level.setBlock(bed.offset(i, 0, 0), ConcordRegistry.ENGINE_BED.get().defaultBlockState()
                    .setValue(dev.concord.steam.EngineBedBlock.AXIS, Direction.Axis.X), 3);
            level.setBlock(bed.offset(i, 1, 0), ConcordRegistry.SMALL_CYLINDER.get().defaultBlockState(), 3);
        }
        level.setBlock(bed.offset(0, 2, 0), ConcordRegistry.GOVERNOR.get().defaultBlockState(), 3);
        level.setBlock(bed.offset(2, 0, 0), ConcordRegistry.FLYWHEEL.get().defaultBlockState()
                .setValue(dev.concord.power.FlywheelBlock.AXIS, Direction.Axis.X), 3);
        level.setBlock(bed.offset(3, 0, 0), ConcordRegistry.SHAFT.get().defaultBlockState()
                .setValue(dev.concord.power.ShaftBlock.AXIS, Direction.Axis.X), 3);
    }

    /**
     * The steam plant, north-west of the Town Hall (floor: its floor level). A boiler 5 × 4 × 5 (hollow
     * 3 × 2 × 3) on a 3 × 3 grate of fireboxes with coal, a creative water source against its feed
     * valve, its steam valve piped down to the north faces of an engine's cylinders west of it; a
     * second engine and a condenser (as SteamTests builds them) on creative steam, further north.
     */
    private static void steam(ServerLevel level, BlockPos floor) {
        BlockPos o = floor.offset(-8, 1, -14); // the shell's lowest corner: the grate under it at floor level
        for (int x = 0; x <= 4; x++) for (int y = 0; y <= 3; y++) for (int z = 0; z <= 4; z++) {
            boolean wall = x == 0 || x == 4 || y == 0 || y == 3 || z == 0 || z == 4;
            if (wall) level.setBlock(o.offset(x, y, z), ConcordRegistry.BOILER_SHELL.get().defaultBlockState(), 3);
        }
        for (int x = 1; x <= 3; x++) for (int z = 1; z <= 3; z++) {
            BlockPos at = o.offset(x, -1, z);
            level.setBlock(at, ConcordRegistry.FIREBOX.get().defaultBlockState(), 3);
            if (level.getBlockEntity(at) instanceof dev.concord.block.FireboxBlockEntity box) {
                box.put(dev.concord.block.FireboxBlockEntity.FUEL, new ItemStack(Items.COAL, 64));
            }
            dev.concord.heat.Flues.changed(level, at);
        }
        level.setBlock(o.offset(0, 1, 2), ConcordRegistry.BOILER.get().defaultBlockState(), 3);
        level.setBlock(o.offset(4, 1, 2), ConcordRegistry.BOILER_FEED.get().defaultBlockState(), 3);
        source(level, o.offset(5, 1, 2), "water", 0.2, 1000e3, 15);
        level.setBlock(o.offset(2, 3, 2), ConcordRegistry.SAFETY_VALVE.get().defaultBlockState(), 3);
        level.setBlock(o.offset(1, 3, 2), ConcordRegistry.STEAM_VALVE.get().defaultBlockState(), 3);
        // Up out of the roof, west over the wall, down to the cylinders' level, and along to both.
        pipe(level, o.offset(1, 4, 2), Direction.DOWN, Direction.WEST);
        pipe(level, o.offset(0, 4, 2), Direction.EAST, Direction.WEST);
        pipe(level, o.offset(-1, 4, 2), Direction.EAST, Direction.DOWN);
        for (int y = 1; y <= 3; y++) pipe(level, o.offset(-1, y, 2), Direction.UP, Direction.DOWN);
        pipe(level, o.offset(-1, 0, 2), Direction.UP, Direction.SOUTH, Direction.WEST);
        pipe(level, o.offset(-2, 0, 2), Direction.EAST, Direction.SOUTH);
        engine(level, o.offset(-2, -1, 3)); // its cylinders at (-2, 0, 3) and (-1, 0, 3), under the two pipes
        // A second engine on creative steam, and a condenser.
        BlockPos bed = floor.offset(-2, 0, -20);
        engine(level, bed);
        source(level, bed.offset(0, 1, -1), "steam", 1, 600e3, 170);
        pipe(level, bed.offset(1, 1, -1), Direction.WEST, Direction.SOUTH);
        BlockPos shell = floor.offset(4, 1, -22);
        level.setBlock(shell, ConcordRegistry.CONDENSER.get().defaultBlockState().setValue(dev.concord.steam.CondenserBlock.AXIS, Direction.Axis.X), 3);
        level.setBlock(shell.below(), ConcordRegistry.HOTWELL.get().defaultBlockState(), 3);
        level.setBlock(shell.east(), ConcordRegistry.WATER_BOX.get().defaultBlockState().setValue(dev.concord.steam.WaterBoxBlock.AXIS, Direction.Axis.X)
                .setValue(dev.concord.steam.WaterBoxBlock.INLET, Direction.NORTH), 3);
        source(level, shell.east().north(), "water", 0.5, 100e3, 15);
        pipe(level, shell.above(), Direction.DOWN, Direction.UP);
        source(level, shell.above(2), "steam", 50 / 3600.0, 600e3, 170);
    }

    /** The rough ground test's seed and bodies (the body cap for the test, and the settlement's size). */
    private record Rough(long seed, int bodies) {
    }

    /** The ground over the Town Hall's claim, built. */
    private static Terrain ground(ServerLevel level, BlockPos hall, long seed) {
        int r = ConcordConfig.CLAIM_RADIUS.get();
        int x0 = ((hall.getX() >> 4) - r) * 16, z0 = ((hall.getZ() >> 4) - r) * 16, size = (2 * r + 1) * 16;
        Terrain t = Terrain.of(seed, x0, z0, size, hall.getX() - x0, hall.getZ() - z0);
        t.build(level, hall.getY() - 1);
        return t;
    }

    /** Puts every body down on the ground: an eighth in pits and on mesas, taking turns, the rest anywhere off the house. */
    private static String scatter(ServerLevel level, ConcordData data, Settlement s, Terrain t, int floorY, long seed) {
        Random r = new Random(seed ^ 0x5DEECE66DL);
        List<ConcordVillager> mobs = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) {
            if (v.entity() != null && level.getEntity(v.entity()) instanceof ConcordVillager mob) mobs.add(mob);
        }
        Collections.shuffle(mobs, r);
        int features = mobs.size() / 8, inPits = 0, onMesas = 0;
        for (int i = 0; i < mobs.size(); i++) {
            int x, z;
            if (i < features && (i % 2 == 0 ? !t.pits.isEmpty() : !t.mesas.isEmpty())) {
                int[] f = i % 2 == 0 ? t.pits.get(r.nextInt(t.pits.size())) : t.mesas.get(r.nextInt(t.mesas.size()));
                x = f[0] + (i % 2 == 0 ? 0 : r.nextInt(3) - 1);
                z = f[1] + (i % 2 == 0 ? 0 : r.nextInt(3) - 1);
                if (i % 2 == 0) inPits++;
                else onMesas++;
            } else {
                do {
                    x = 1 + r.nextInt(t.size - 2);
                    z = 1 + r.nextInt(t.size - 2);
                } while (t.fromHall(x, z) < 6);
            }
            BlockPos at = t.stand(x, z, floorY);
            ConcordVillager mob = mobs.get(i);
            mob.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            mob.getNavigation().stop();
        }
        return mobs.size() + " bodies put down, " + inPits + " in pits and " + onMesas + " on mesas";
    }

    /** Each body that can walk to the Town Hall now (true), can't (false), or can't be asked (absent: mid-air, out of range). */
    private static Map<UUID, Boolean> reach(ServerLevel level, ConcordData data, Settlement s) {
        Map<UUID, Boolean> out = new java.util.HashMap<>();
        Optional<Long> spot = Villagers.hallSpot(level, data, s);
        if (spot.isEmpty()) return out;
        long p = spot.get();
        BlockPos stand = new BlockPos(RoomScanner.unpackX(p), RoomScanner.unpackY(p), RoomScanner.unpackZ(p));
        Access.Destination hall = new Access.Destination(s.townHall(), List.of(s.townHall()), List.of(stand));
        for (VillagerRecord v : data.villagersOf(s)) {
            if (v.entity() == null || !(level.getEntity(v.entity()) instanceof ConcordVillager mob)) continue;
            Boolean ok = Access.check(mob, mob.getUUID(), hall);
            if (ok != null) out.put(v.id(), ok);
        }
        return out;
    }

    /** The ten Town Halls: in a row along x, far enough apart that their claims leave a chunk between. */
    private static List<BlockPos> apart(GameTestHelper helper) {
        int r = ConcordConfig.CLAIM_RADIUS.get();
        int step = (2 * r + 2) * 16;
        BlockPos first = helper.absolutePos(HALL).offset(AWAY, 0, 0);
        List<BlockPos> out = new ArrayList<>();
        for (int i = 0; i < SETTLEMENTS; i++) out.add(first.offset(i * step, 0, 0));
        return out;
    }

    /** A plank box 7 × 7 and three high inside round a Town Hall (absolute), a door in its north wall, cleared round. */
    private static void house(ServerLevel level, BlockPos hall) {
        BlockPos o = hall.offset(-3, -1, -3);
        for (int x = -2; x < 9; x++) for (int z = -2; z < 9; z++) for (int y = 0; y <= 5; y++) {
            level.setBlock(o.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        }
        for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) for (int y = 0; y <= 4; y++) {
            boolean shell = y == 0 || y == 4 || x == 0 || x == 6 || z == 0 || z == 6;
            if (shell) level.setBlock(o.offset(x, y, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
        }
        level.setBlock(o.offset(3, 1, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), 2);
        level.setBlock(o.offset(3, 2, 0), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 2);
        level.setBlock(hall, ConcordRegistry.TOWN_HALL.get().defaultBlockState(), 3);
    }

    /** Disbands whatever an earlier run left at a Town Hall or on its claim. */
    private static void clear(ServerLevel level, ConcordData data, String dim, BlockPos hall) {
        data.settlementAtHall(dim, hall).ifPresent(s -> SettlementService.disband(level.getServer(), s, List.of()));
        for (long chunk : SettlementService.startingClaim(hall)) {
            data.claimOwner(dim, chunk).ifPresent(s -> SettlementService.disband(level.getServer(), s, List.of()));
        }
    }

    private static void run(GameTestHelper helper, String what, List<BlockPos> halls, int each, int days, double budget, Rough rough) {
        run(helper, what, halls, each, days, budget, rough, false);
    }

    /** With works, rough is only the body cap: the ground is flat, and the works are built round the first Town Hall. */
    private static void run(GameTestHelper helper, String what, List<BlockPos> halls, int each, int days, double budget, Rough rough,
                            boolean works) {
        ServerLevel level = helper.getLevel();
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        int usualCap = ConcordConfig.PHYSICAL_CAP.get();
        if (rough != null) ConcordConfig.PHYSICAL_CAP.set(Math.min(256, rough.bodies()));
        Runnable restoreCap = () -> ConcordConfig.PHYSICAL_CAP.set(usualCap);
        for (BlockPos hall : halls) clear(level, data, dim, hall);
        Terrain terrain = rough == null || works ? null : ground(level, halls.get(0), rough.seed());
        if (works) flatten(level, halls.get(0));
        for (BlockPos hall : halls) house(level, hall);

        // Founded through a player, as the game founds them: the capital, then the rest with settlers from it.
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        List<Settlement> founded = new ArrayList<>();
        String problem = null;
        for (int i = 0; i < halls.size() && problem == null; i++) {
            BlockPos hall = halls.get(i);
            player.moveTo(hall.getX() + 0.5, hall.getY(), hall.getZ() + 1.5);
            Optional<net.minecraft.network.chat.Component> site = SettlementService.checkSite(player, level, hall);
            if (site.isPresent()) {
                problem = "settlement " + (i + 1) + "'s site wasn't taken: " + site.get().getString();
                break;
            }
            List<Allocation> takes = List.of();
            if (i > 0) {
                Settlement capital = founded.get(0);
                int need = ConcordConfig.SETTLERS_REQUIRED.get();
                int short_ = need - SettlementService.spare(data, capital);
                if (short_ > 0) Villagers.add(level, data, capital, short_);
                takes = List.of(new Allocation(capital.id(), need));
            }
            SettlementService.found(player, hall, "Stressers", "Stress " + (i + 1), takes);
            Optional<Settlement> s = data.settlementAtHall(dim, hall);
            if (s.isEmpty()) problem = "settlement " + (i + 1) + " wasn't founded";
            else founded.add(s.get());
        }
        String built = problem == null && works ? works(level, data, dim, player, halls.get(0)) : null;
        // Its connection takes no mod payloads, so it goes before the tick runs (a survey's lore would crash it).
        level.getServer().getPlayerList().remove(player);
        if (problem != null) {
            for (Settlement s : founded) SettlementService.disband(level.getServer(), s, List.of());
            restoreCap.run();
            helper.fail(problem);
            return;
        }
        for (Settlement s : founded) Villagers.add(level, data, s, Math.max(0, each - data.villagersOf(s).size()));
        int startHeads = heads(data, founded);
        LOG.info("stress test {}: founded, {} villagers, {} days, budget {} ms a tick", what, startHeads, days, budget);
        if (built != null) {
            Villagers.embodyMissing(level, data, founded.get(0));
            LOG.info("stress test {}: {}", what, built);
            helper.runAfterDelay(40, () -> preheat(level, halls.get(0)));
        }
        Set<UUID> startedStuck = new HashSet<>();
        if (terrain != null) {
            Settlement s = founded.get(0);
            Villagers.embodyMissing(level, data, s);
            String put = scatter(level, data, s, terrain, halls.get(0).getY() - 1, rough.seed());
            helper.runAfterDelay(40, () -> { // on their feet by now
                Map<UUID, Boolean> r = reach(level, data, s);
                r.forEach((id, ok) -> {
                    if (!ok) startedStuck.add(id);
                });
                long yes = r.values().stream().filter(b -> b).count();
                LOG.info("stress test {}: seed {}, {} pits, {} mesas; {}; {} can walk to the Town Hall, {} can't, {} couldn't be asked",
                        what, rough.seed(), terrain.pits.size(), terrain.mesas.size(), put, yes, r.size() - yes,
                        bodies(data, founded) - r.size());
            });
        }

        long[] tick = new long[DAY];
        int[] n = {0};
        long[] last = {0};
        double[] total = {0};
        TickSchedule.measure(true);
        TickWatch slow = TickWatch.slowOnly(helper, what);
        spark(level, ("spark profiler start " + System.getProperty("concord.stressSparkArgs", "")).trim()); // -PstressSparkArgs="--only-ticks-over 10"
        Build.eachTick(helper, () -> {
            long now = System.nanoTime();
            if (last[0] != 0 && n[0] < tick.length) tick[n[0]++] = now - last[0];
            last[0] = now;
        });
        for (int day = 1; day <= days; day++) {
            int d = day;
            helper.runAfterDelay((long) DAY * day, () -> {
                long[] t = Arrays.copyOf(tick, n[0]);
                n[0] = 0;
                Arrays.sort(t);
                double mean = t.length == 0 ? 0 : Arrays.stream(t).sum() / 1e6 / t.length;
                double p99 = t.length == 0 ? 0 : t[Math.min(t.length - 1, (int) (t.length * 0.99))] / 1e6;
                double worst = t.length == 0 ? 0 : t[t.length - 1] / 1e6;
                long over = Arrays.stream(t).filter(x -> x > 50_000_000L).count();
                total[0] += mean;
                LOG.info("stress test {}: day {}: {} villagers, {} with bodies; a tick {} ms mean, {} ms 99th, {} ms worst, {} over 50 ms; steps {}",
                        what, d, heads(data, founded), bodies(data, founded), f(mean), f(p99), f(worst), over, steps(TickSchedule.takeMeasured()));
                if (works) LOG.info("stress test {}: day {}: {}; {}", what, d, plant(level, halls.get(0)), wood(level, halls.get(0)));
                if (d < days) return;
                slow.stop();
                TickSchedule.measure(false);
                spark(level, "spark profiler stop --save-to-file --comment stress-" + what.replace(' ', '-'));
                boolean there = founded.stream().allMatch(s -> data.settlement(s.id()).isPresent());
                int endHeads = heads(data, founded);
                int stillStuck = 0, unknown = 0;
                if (terrain != null && there) {
                    Map<UUID, Boolean> r = reach(level, data, founded.get(0));
                    for (UUID id : startedStuck) {
                        Boolean ok = r.get(id);
                        if (ok == null) unknown++;
                        else if (!ok) stillStuck++;
                    }
                    long cant = r.values().stream().filter(b -> !b).count();
                    LOG.info("stress test {}: at the end, of the {} that started stuck {} can walk to the Town Hall, {} can't, {} couldn't be asked; {} of all can't",
                            what, startedStuck.size(), startedStuck.size() - stillStuck - unknown, stillStuck, unknown, cant);
                }
                restoreCap.run();
                for (int i = founded.size() - 1; i >= 0; i--) {
                    data.settlement(founded.get(i).id()).ifPresent(s -> SettlementService.disband(level.getServer(), s, List.of()));
                }
                double overall = total[0] / days;
                if (!there) helper.fail("a settlement was gone after " + days + " days");
                else if (endHeads < startHeads) helper.fail((startHeads - endHeads) + " villagers died (nothing here should kill anyone in " + days + " days)");
                else if (stillStuck > 0) helper.fail(stillStuck + " of the " + startedStuck.size() + " that started stuck still can't walk to the Town Hall");
                else if (slow.ours > OURS_A_DAY * days) helper.fail(slow.ours + " ticks had something of the mod's take over " + Math.round(TickWatch.BUDGET)
                        + " ms by itself (the log's \"slow tick\" lines say what), over the " + OURS_A_DAY + " a day allowed");
                else if (overall > budget) helper.fail("a tick took " + f(overall) + " ms on average, over the " + f(budget) + " ms budget");
                else helper.succeed();
            });
        }
    }

    /** A spark command, if asked for (-PstressSpark, spark in run/gametest/mods): profiles go to run/gametest/config/spark. */
    private static void spark(ServerLevel level, String command) {
        if (!Boolean.getBoolean("concord.stressSpark")) return;
        var server = level.getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
    }

    private static int heads(ConcordData data, List<Settlement> ss) {
        int n = 0;
        for (Settlement s : ss) n += data.settlement(s.id()).map(x -> data.villagersOf(x).size()).orElse(0);
        return n;
    }

    private static int bodies(ConcordData data, List<Settlement> ss) {
        int n = 0;
        for (Settlement s : ss) {
            Optional<Settlement> now = data.settlement(s.id());
            if (now.isEmpty()) continue;
            for (VillagerRecord v : data.villagersOf(now.get())) if (v.entity() != null) n++;
        }
        return n;
    }

    /** Each step's mean ms a tick over the day and its worst single run, dearest first. */
    private static String steps(Map<String, long[]> m) {
        List<Map.Entry<String, long[]>> es = new ArrayList<>(m.entrySet());
        es.sort((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, long[]> e : es) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(e.getKey()).append(' ').append(f(e.getValue()[0] / 1e6 / DAY)).append(" (worst ").append(f(e.getValue()[2] / 1e6)).append(')');
        }
        return sb.toString();
    }

    private static String f(double x) {
        return String.format(Locale.ROOT, "%.3f", x);
    }
}
