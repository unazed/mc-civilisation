package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.QuernBlockEntity;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Workshops;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.concord.gametest.Yard.Step.hold;
import static dev.concord.gametest.Yard.Step.until;

/**
 * A workshop worker in a real world, with a body (WorkshopWorkGoal) and without one
 * (Unseen.workshop), through the one plan (WorkshopWork); each case twice, the same setup and
 * checks. The workshop is a house of its own east of the stockpile's (controller at 12 0 1), with
 * a quern in it at 14 0 1: its recipe (wheat to flour, by hand) is worked out from what the
 * stockpiles hold. The clock is at 09:00 (workshops work any hour).
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class WorkshopTests {
    private WorkshopTests() {
    }

    private static final BlockPos SHOP = new BlockPos(12, 0, 1), QUERN = new BlockPos(14, 0, 1);

    private record Shop(Yard y, VillagerRecord v) {
        QuernBlockEntity quern() {
            return y.helper.getBlockEntity(QUERN);
        }

        int quernWheat() {
            return quern().holds().getOrDefault("minecraft:wheat", 0);
        }

        int quernFlour() {
            return quern().holds().getOrDefault("concord:flour", 0);
        }

        int flour() {
            return y.stocked(ConcordRegistry.FLOUR.get()) + y.holding(v, ConcordRegistry.FLOUR.get()) + quernFlour();
        }

        int wheat() {
            return y.stocked(Items.WHEAT) + y.holding(v, Items.WHEAT) + quernWheat();
        }

        String state() {
            return String.format(java.util.Locale.ROOT, "stockpile %d wheat %d flour, quern %d wheat %d flour, %s holds %s, status %s",
                    y.stocked(Items.WHEAT), y.stocked(ConcordRegistry.FLOUR.get()), quernWheat(), quernFlour(), v.name(),
                    y.hands(v).carried(), Workshops.status(v.id()));
        }
    }

    /** The yard with a workshop (its door walled off outside, if so), so much wheat stocked, and the first villager pinned to it. */
    private static Shop shop(GameTestHelper helper, boolean bodies, String name, int wheat, boolean walled) {
        Yard y = Yard.found(helper, bodies, name);
        if (y == null) return null;
        Yard.house(helper, 11, 0);
        if (walled) {
            for (int x = 12; x <= 14; x++) for (int h = 0; h <= 2; h++) helper.setBlock(new BlockPos(x, h, 5), Blocks.GLASS);
        }
        y.place(SHOP, ConcordRegistry.WORKSHOP.get());
        helper.setBlock(QUERN, ConcordRegistry.QUERN.get());
        if (wheat > 0) y.stock(Items.WHEAT, wheat);
        y.clock(9, 0);
        VillagerRecord v = y.worker();
        y.staff(SHOP, v);
        return new Shop(y, v);
    }

    // ---- fetch, mill, haul ----

    /** Eight wheat in the stockpile: fetched, milled at the quern by hand, and the eight flour carried back. */
    private static void mills(GameTestHelper helper, boolean bodies, String name) {
        Shop w = shop(helper, bodies, name, 8, false);
        if (w == null) return;
        Yard y = w.y();
        y.run(until("milled and stocked", 3000, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            boolean done = y.stocked(ConcordRegistry.FLOUR.get()) == 8 && w.wheat() == 0 && w.quernFlour() == 0
                    && y.hands(w.v()).carriedCount() == 0;
            return done ? null : w.state();
        }).then(() -> y.log("milled: %s", w.state())));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_mill_body", timeoutTicks = 3200)
    public static void aWorkshopMillsWheatIntoFlourWithABody(GameTestHelper helper) {
        mills(helper, true, "shop mill, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_mill_unseen", timeoutTicks = 3200)
    public static void aWorkshopMillsWheatIntoFlourWithoutABody(GameTestHelper helper) {
        mills(helper, false, "shop mill, unseen");
    }

    // ---- no input ----

    /** No wheat anywhere: the worker waits and nothing is made. Then four wheat are stocked, and four flour come back. */
    private static void waitsForWheat(GameTestHelper helper, boolean bodies, String name) {
        Shop w = shop(helper, bodies, name, 0, false);
        if (w == null) return;
        Yard y = w.y();
        y.run(hold("nothing made without wheat", 600, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            if (!y.abs(SHOP).equals(y.now(w.v()).workplace())) return w.v().name() + " lost the job";
            return w.flour() == 0 && y.hands(w.v()).carriedCount() == 0 ? null : w.state();
        }).then(() -> {
            y.log("waiting: %s", w.state());
            y.stock(Items.WHEAT, 4);
        }), until("milled once wheat came", 2500, () -> {
            boolean done = y.stocked(ConcordRegistry.FLOUR.get()) == 4 && w.wheat() == 0 && w.quernFlour() == 0
                    && y.hands(w.v()).carriedCount() == 0;
            return done ? null : w.state();
        }).then(() -> y.log("milled: %s", w.state())));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_wait_body", timeoutTicks = 3300)
    public static void aWorkshopWithoutWheatWaitsThenMillsWithABody(GameTestHelper helper) {
        waitsForWheat(helper, true, "shop wait, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_wait_unseen", timeoutTicks = 3300)
    public static void aWorkshopWithoutWheatWaitsThenMillsWithoutABody(GameTestHelper helper) {
        waitsForWheat(helper, false, "shop wait, unseen");
    }

    // ---- out of reach ----

    /** The workshop's door walled off outside with glass: nothing is milled, and none of the wheat is lost. */
    private static void walledOff(GameTestHelper helper, boolean bodies, String name) {
        Shop w = shop(helper, bodies, name, 8, true);
        if (w == null) return;
        Yard y = w.y();
        y.run(hold("nothing milled behind the wall, no wheat lost", 1500, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            return w.flour() == 0 && w.wheat() == 8 ? null : w.state();
        }).then(() -> y.log("walled: %s", w.state())));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_walled_body", timeoutTicks = 1700)
    public static void aWalledOffWorkshopIsLeftAloneWithABody(GameTestHelper helper) {
        walledOff(helper, true, "shop walled, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_walled_unseen", timeoutTicks = 1700)
    public static void aWalledOffWorkshopIsLeftAloneWithoutABody(GameTestHelper helper) {
        walledOff(helper, false, "shop walled, unseen");
    }
}
