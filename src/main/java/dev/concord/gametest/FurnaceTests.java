package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.ShaftFurnaceBlockEntity;
import dev.concord.block.TuyereBlock;
import dev.concord.data.ConcordData;
import dev.concord.settlement.Smelters;
import dev.concord.sim.Smelting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A shaft furnace in the world, smelted through the heat model and the flue network: a brick shaft
 * one block across and three high, a tuyere at its foot, its top with three flues over it, charged
 * with malachite and charcoal, lit and left on its own draught until it's done, then tapped. Logs
 * what it measured ("furnace test ...").
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class FurnaceTests {
    private FurnaceTests() {
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");
    private static final BlockPos TOP = new BlockPos(3, 5, 3), TUYERE = new BlockPos(2, 2, 3);
    private static final int MINUTES = 60;

    /** Brick round x, z 2–4, y 1–5; the shaft up its middle from y 2 to 4; the tuyere west at its foot; the top and its flue. */
    private static void build(GameTestHelper helper) {
        for (int x = 2; x <= 4; x++) for (int y = 1; y <= 5; y++) for (int z = 2; z <= 4; z++) {
            boolean inside = x == 3 && z == 3 && y >= 2 && y <= 4;
            helper.setBlock(new BlockPos(x, y, z), inside ? Blocks.AIR.defaultBlockState() : Blocks.BRICKS.defaultBlockState());
        }
        helper.setBlock(TUYERE, ConcordRegistry.TUYERE.get().defaultBlockState().setValue(TuyereBlock.FACING, Direction.WEST));
        helper.setBlock(TOP, ConcordRegistry.SHAFT_FURNACE.get().defaultBlockState());
        for (int i = 1; i <= 3; i++) Build.flue(helper, TOP.above(i), Direction.DOWN, Direction.UP);
    }

    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * MINUTES)
    public static void aFurnaceOfMalachiteSmeltsOnItsOwnDraughtToSomeOfItsCopper(GameTestHelper helper) {
        smelt(helper, Smelting.MALACHITE, 0, net.minecraft.world.item.Items.COPPER_INGOT);
    }

    /** Charged with malachite and an eighth of cassiterite: what it taps is bronze, no copper or tin beside it. */
    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * MINUTES)
    public static void aFurnaceOfMalachiteAndCassiteriteTapsBronze(GameTestHelper helper) {
        smelt(helper, Smelting.MALACHITE, dev.concord.sim.Alloys.added(dev.concord.sim.Alloys.BRONZE, Smelting.holds(3), Smelting.MALACHITE.copper(), Smelting.CASSITERITE.copper()), ConcordRegistry.BRONZE_INGOT.get());
    }

    /** Charged with hematite, cold and on its own draught: a bloom or so and slag, and no copper ore goes in beside it. */
    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * MINUTES)
    public static void aFurnaceOfHematiteGivesBlooms(GameTestHelper helper) {
        smelt(helper, Smelting.HEMATITE, 0, ConcordRegistry.IRON_BLOOM.get());
    }

    /**
     * A bloom on a forge over a firebox with a chimney: heated through, then hammered on an anvil by
     * itself, with nothing beside it, into a wrought iron ingot; five of them leave a slag.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 12000)
    public static void aBloomIsHeatedAndHammeredIntoWroughtIron(GameTestHelper helper) {
        BlockPos at = new BlockPos(3, 1, 3), beside = new BlockPos(5, 1, 3);
        dev.concord.block.FireboxBlockEntity fire = Build.firebox(helper, at, net.minecraft.world.item.Items.CHARCOAL, 48);
        Build.flue(helper, at.east(), Direction.WEST, Direction.UP);
        for (int y = 2; y <= 5; y++) Build.flue(helper, at.east().above(y - 1), Direction.DOWN, Direction.UP);
        helper.setBlock(at.above(), ConcordRegistry.FORGE.get());
        helper.setBlock(beside, ConcordRegistry.SMITHS_ANVIL.get());
        dev.concord.block.ForgeBlockEntity forge = helper.getBlockEntity(at.above());
        dev.concord.block.SmithsAnvilBlockEntity anvil = helper.getBlockEntity(beside);
        forge.put(new net.minecraft.world.item.ItemStack(ConcordRegistry.IRON_BLOOM.get(), 5));
        int[] ticks = {0};
        helper.onEachTick(() -> {
            if (++ticks[0] % 1000 == 0) LOG.info("bloom test: {} ticks, forge {} °C, fire {} °C", ticks[0], Math.round(forge.temperature() - 273.15), Math.round(fire.temperature() - 273.15));
        });
        helper.succeedWhen(() -> {
            if (forge.holds().getOrDefault("concord:hot_iron_bloom", 0) != 5) {
                helper.fail("not heated yet: forge " + forge.holds() + " at " + Math.round(forge.temperature() - 273.15) + " °C, fire " + Math.round(fire.temperature() - 273.15) + " °C");
            }
            LOG.info("bloom test: heated after {} ticks, forge {} °C", ticks[0], Math.round(forge.temperature() - 273.15));
            var bloom = forge.take("concord:hot_iron_bloom", 5);
            for (int i = 0; i < 9; i++) {
                anvil.pick(i);
                if (anvil.put(bloom.copy()) == 5) break;
            }
            for (int i = 0; i < 100; i++) anvil.work(20, "");
            if (!anvil.holds().equals(java.util.Map.of("concord:wrought_iron", 5, "concord:slag", 1))) helper.fail("five blooms hammered: " + anvil.holds());
            if (anvil.take("concord:slag", 1).getCount() != 1) helper.fail("its slag can't be taken off");
        });
    }

    /** A charge of an ore lit cold on its own draught and tapped, so many of it tin's: some of what it should make, and only that and slag. */
    private static void smelt(GameTestHelper helper, Smelting.Ore of, int tin, net.minecraft.world.item.Item made) {
        build(helper);
        var level = helper.getLevel();
        BlockPos top = helper.absolutePos(TOP);
        ConcordData data = ConcordData.get(level.getServer());
        int ore = Smelting.holds(3), charcoal = ore * 2;
        double[] seen = {-273, 0}; // hottest (°C), the most air (kg/s)
        int[] second = {0};
        helper.runAfterDelay(60, () -> {
            Smelters.forget(level, top);
            ShaftFurnaceBlockEntity k = helper.getBlockEntity(TOP);
            if (k.addOre(Smelting.CASSITERITE.id(), tin) + k.addOre(of.id(), ore - tin) != ore) helper.fail("it held " + k.ore() + " ore of " + ore);
            boolean iron = of.metal().equals(dev.concord.sim.Alloys.IRON);
            if (k.takes(Smelting.HEMATITE.id()) != iron || k.takes(Smelting.MALACHITE.id()) == iron) helper.fail("iron and copper ore would go in together");
            k.addFuel(Smelters.CHARCOAL, charcoal, charcoal);
            String why = Smelters.light(level, data, top, true);
            if (why != null) helper.fail("it wouldn't light: " + why);
        });
        helper.succeedWhen(() -> {
            ShaftFurnaceBlockEntity k = helper.getBlockEntity(TOP);
            Smelting.Burn b = k.burn();
            if (level.getGameTime() % 20 == 0) {
                second[0]++;
                seen[0] = Math.max(seen[0], k.temperature() - 273.15);
                seen[1] = Math.max(seen[1], k.air());
            }
            if (b.phase != Smelting.Phase.DONE) {
                helper.fail("not done yet: " + b.phase + " at " + Math.round(k.temperature() - 273.15) + " °C, " + Math.round(b.reduced * 100) + "% reduced");
            }
            boolean shortOfFuel = b.shortOfFuel();
            int left = b.unburnt();
            var got = Smelters.tap(level, null, top);
            int ingots = got.stream().filter(s -> s.is(made)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
            int other = got.stream().filter(s -> !s.is(made) && !s.is(ConcordRegistry.SLAG.get())).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
            int slag = got.stream().filter(s -> s.is(ConcordRegistry.SLAG.get())).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
            LOG.info("furnace test: {} {} ({} of it cassiterite), hottest {} °C, done after {} s, most air {} g/s, {} charcoal burnt, {} {}, {} slag",
                    ore, of.id(), tin, Math.round(seen[0]), second[0], Math.round(seen[1] * 1000), charcoal - left, ingots, made, slag);
            if (other > 0) helper.fail("it gave " + other + " of something besides " + made + " and slag: " + got);
            if (shortOfFuel) helper.fail("it ran out of charcoal");
            // Cold, on its own draught, it runs short of where its slag lets the copper down: some of its copper, never most of it.
            Build.between(helper, "its hottest (°C)", seen[0], 850, Smelting.RUNS_FREE - 273.15);
            Build.between(helper, "what " + ore + " ore gave", ingots, made == ConcordRegistry.IRON_BLOOM.get() ? 1 : 2, ore * of.copper() * 0.75);
            if (k.fuel() != left) helper.fail("its unburnt charcoal wasn't kept for the next charge: " + k.fuel() + " of " + left);
        });
    }
}
