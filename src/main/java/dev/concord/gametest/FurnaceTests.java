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
        smelt(helper, 0);
    }

    /** Charged with malachite and an eighth of cassiterite: what it taps is bronze, no copper or tin beside it. */
    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * MINUTES)
    public static void aFurnaceOfMalachiteAndCassiteriteTapsBronze(GameTestHelper helper) {
        smelt(helper, dev.concord.sim.Alloys.added(dev.concord.sim.Alloys.BRONZE, Smelting.holds(3), Smelting.MALACHITE.copper(), Smelting.CASSITERITE.copper()));
    }

    /** A charge lit cold on its own draught and tapped, so many of its ore tin's. */
    private static void smelt(GameTestHelper helper, int tin) {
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
            if (k.addOre(Smelting.CASSITERITE.id(), tin) + k.addOre(Smelting.MALACHITE.id(), ore - tin) != ore) helper.fail("it held " + k.ore() + " ore of " + ore);
            k.addCharcoal(charcoal, charcoal);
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
            net.minecraft.world.item.Item made = tin > 0 ? ConcordRegistry.BRONZE_INGOT.get() : net.minecraft.world.item.Items.COPPER_INGOT;
            int ingots = got.stream().filter(s -> s.is(made)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
            int other = got.stream().filter(s -> !s.is(made) && !s.is(ConcordRegistry.SLAG.get())).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
            int slag = got.stream().filter(s -> s.is(ConcordRegistry.SLAG.get())).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
            LOG.info("furnace test: {} ore ({} of it cassiterite), hottest {} °C, done after {} s, most air {} g/s, {} charcoal burnt, {} {}, {} slag",
                    ore, tin, Math.round(seen[0]), second[0], Math.round(seen[1] * 1000), charcoal - left, ingots, tin > 0 ? "bronze" : "copper", slag);
            if (other > 0) helper.fail("it gave " + other + " of something besides " + (tin > 0 ? "bronze" : "copper") + " and slag: " + got);
            if (shortOfFuel) helper.fail("it ran out of charcoal");
            // Cold, on its own draught, it runs short of where its slag lets the copper down: some of its copper, never most of it.
            Build.between(helper, "its hottest (°C)", seen[0], 850, Smelting.RUNS_FREE - 273.15);
            Build.between(helper, "ingots from " + ore + " ore", ingots, 2, ore * Smelting.MALACHITE.copper() * 0.75);
            if (k.charcoal() != left) helper.fail("its unburnt charcoal wasn't kept for the next charge: " + k.charcoal() + " of " + left);
        });
    }
}
