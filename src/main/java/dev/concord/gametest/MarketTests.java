package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.MarketCounterBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Economy;
import dev.concord.settlement.Mint;
import dev.concord.settlement.Purses;
import dev.concord.settlement.Shifts;
import dev.concord.settlement.WorkPlan;
import dev.concord.sim.Timetables;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static dev.concord.gametest.Yard.Step.until;

/** A market in the yard (economy.md, Currency): coin from the treasury to a purse at payday, goods to its shelves, and a villager's coin back for them. */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class MarketTests {
    private MarketTests() {
    }

    private static final BlockPos MARKET = new BlockPos(14, 0, 1), SHELF = new BlockPos(14, 0, 2), COUNTER = new BlockPos(12, 0, 2);

    private static void trades(GameTestHelper helper, boolean bodies, String name) {
        Yard y = Yard.found(helper, bodies, name);
        if (y == null) return;
        Yard.house(helper, 11, 0);
        helper.setBlock(SHELF, Blocks.BARREL);
        helper.setBlock(COUNTER, ConcordRegistry.MARKET_COUNTER.get().defaultBlockState().setValue(MarketCounterBlock.FACING, Direction.SOUTH));
        y.place(MARKET, ConcordRegistry.MARKET.get());
        var s = y.data.claimOwner(y.dim, ChunkPos.asLong(y.abs(MARKET))).orElseThrow();
        EconomyData eco = EconomyData.get(y.level.getServer());
        var se = eco.settlement(s.id());
        y.stock(Items.LEATHER_BOOTS, 10);
        Container barrel = helper.getBlockEntity(Yard.BARRELS.get(1));
        barrel.setItem(0, Mint.stamp(y.level, y.abs(MARKET), new ItemStack(ConcordRegistry.COPPER_COIN.get(), 40)));
        ConcordData.Sale sale = new ConcordData.Sale();
        sale.keep = 8;
        y.data.shop(y.dim, y.abs(MARKET)).goods.put("minecraft:leather_boots", sale);
        se.coinWorth = Economy.labour(y.level, eco.colony(s.colonyId()), "minecraft:leather_boots"); // a coin a pair
        // Six in the evening: the shopkeeper's later day has hours to go, and everyone else is off.
        y.clock(18, 0);
        VillagerRecord keeper = y.worker(), customer = y.data.villagersOf(s).get(1);
        y.staff(MARKET, keeper);
        Container shelf = helper.getBlockEntity(SHELF);
        long[] paid = {0};
        y.run(until("the shelf's filled to what's kept", 1600, () -> {
            String e = y.embodied(keeper);
            if (e != null) return e;
            int n = shelf.countItem(Items.LEATHER_BOOTS);
            return n == 8 ? null : n + " on the shelf, " + y.stocked(Items.LEATHER_BOOTS) + " in stock, status " + WorkPlan.status(keeper.id());
        }).then(() -> {
            se.coinWages.put("shopkeeper", 5); // not before: a day closing while they stock up would have them buying already
            se.day += 9;
        }), until("paid in coin", 200, () -> {
            int n = Purses.count(eco.villager(keeper.id()));
            return n == 5 && y.stocked(ConcordRegistry.COPPER_COIN.get()) == 35 ? null : n + " in the purse, " + y.stocked(ConcordRegistry.COPPER_COIN.get()) + " in the treasury";
        }).then(() -> {
            paid[0] = se.day;
            eco.villager(customer.id()).purse.add(Mint.stamp(y.level, y.abs(MARKET), new ItemStack(ConcordRegistry.COPPER_COIN.get(), 20)));
            y.data.setKeep(y.dim, y.abs(MARKET), Mint.COPPER, 60); // every coin there is, wherever it's got to
        }),
                until("the customer's bought", 3000, () -> {
                    int left = Purses.count(eco.villager(customer.id())), own = 5 - Purses.count(eco.villager(keeper.id())); // the shopkeeper buys at their own counter too
                    int spent = 20 - left + own, stocked = y.stocked(ConcordRegistry.COPPER_COIN.get());
                    ConcordData.Shop shop = y.data.shopOf(y.dim, y.abs(MARKET));
                    if (!dev.concord.settlement.Workshops.full(y.level, y.data, y.abs(MARKET)).contains(Mint.COPPER)) return "a mint told to keep 60 coins would strike more";
                    boolean closed = se.day != paid[0]; // its day closes at an hour of its own, maybe now: the shopkeeper's paid again, the day's takings start over
                    return left < 20 && stocked == 35 + spent && (closed || shop.coins == spent && shop.customers == (own > 0 ? 2 : 1) && shop.goods.get("minecraft:leather_boots").sold > 0) ? null
                            : left + " left in the purse, the shopkeeper spent " + own + ", " + stocked + " in the treasury, took " + shop.coins + " of " + shop.customers + ", shelf " + shelf.countItem(Items.LEATHER_BOOTS)
                            + ", at " + y.level.getDayTime() % 24000 + ", keeper " + WorkPlan.status(keeper.id()) + ", customer " + WorkPlan.status(customer.id());
                }));
    }

    /** A job with hours of its own keeps them (and its coin wage makes up what meals leave of the going wage). */
    @GameTest(template = Yard.TEMPLATE, batch = "market_hours", timeoutTicks = 1200)
    public static void aJobKeepsItsOwnHoursAndIsPaidUpToTheGoingWage(GameTestHelper helper) {
        Yard y = Yard.found(helper, false, "market, hours");
        if (y == null) return;
        Yard.house(helper, 11, 0);
        helper.setBlock(SHELF, Blocks.BARREL);
        helper.setBlock(COUNTER, ConcordRegistry.MARKET_COUNTER.get().defaultBlockState().setValue(MarketCounterBlock.FACING, Direction.SOUTH));
        y.place(MARKET, ConcordRegistry.MARKET.get());
        var s = y.data.claimOwner(y.dim, ChunkPos.asLong(y.abs(MARKET))).orElseThrow();
        var colony = y.data.colony(s.colonyId()).orElseThrow();
        EconomyData eco = EconomyData.get(y.level.getServer());
        var se = eco.settlement(s.id());
        Container barrel = helper.getBlockEntity(Yard.BARRELS.get(1));
        for (int i = 0; i < 20; i++) barrel.setItem(i, Mint.stamp(y.level, y.abs(MARKET), new ItemStack(ConcordRegistry.COPPER_COIN.get(), 64)));
        y.stock(Items.LEATHER_BOOTS, 10);
        ConcordData.Sale sale = new ConcordData.Sale();
        sale.keep = 8;
        y.data.shop(y.dim, y.abs(MARKET)).goods.put("minecraft:leather_boots", sale); // or a coin counts for half, with nothing to buy
        dev.concord.settlement.Research.grant(y.level.getServer(), colony, dev.concord.sim.Techs.TIMEKEEPING);
        String shop = Timetables.Week.JOBS + "shopkeeper";
        y.data.putTimetable(colony, Timetables.Week.of(new Timetables.Timetable(shop, List.of(new Timetables.Block(Timetables.JOB, 7, 10)), 12)));
        y.data.putTimetable(colony, Timetables.Week.of(new Timetables.Timetable(shop, List.of(), 12))); // no job hours: refused
        y.clock(8, 0);
        VillagerRecord keeper = y.worker();
        y.staff(MARKET, keeper);
        se.coinWages.put("shopkeeper", 0);
        y.run(until("at work by the job's own hours", 200, () -> y.abs(MARKET).equals(Shifts.workingAt(y.level, keeper, 8))
                && Shifts.workingAt(y.level, keeper, 18) == null ? null : "works " + Shifts.of(y.data, keeper)).then(() -> {
                    y.data.setVillagerMeals(keeper, new double[]{0.2}); // poorly fed: their meals leave most of the going wage
                    se.day += 9;
                }),
                until("paid up to the going wage", 200, () -> {
                    double[] pay = eco.villager(keeper.id()).pay;
                    int n = Purses.count(eco.villager(keeper.id()));
                    return n > 0 && pay.length > 0 && pay[pay.length - 1] >= 0.99 ? null : n + " in the purse, pay " + java.util.Arrays.toString(pay);
                }));
    }

    /** With the Town Hall's meals off, someone with coin buys their food, takes it home and eats it at their next sitting. */
    @GameTest(template = Yard.TEMPLATE, batch = "market_food", timeoutTicks = 5000)
    public static void aVillagerBuysTheirFoodAndEatsIt(GameTestHelper helper) {
        Yard y = Yard.found(helper, false, "market, food");
        if (y == null) return;
        Yard.house(helper, 11, 0);
        helper.setBlock(SHELF, Blocks.BARREL);
        helper.setBlock(COUNTER, ConcordRegistry.MARKET_COUNTER.get().defaultBlockState().setValue(MarketCounterBlock.FACING, Direction.SOUTH));
        y.place(MARKET, ConcordRegistry.MARKET.get());
        var s = y.data.claimOwner(y.dim, ChunkPos.asLong(y.abs(MARKET))).orElseThrow();
        EconomyData eco = EconomyData.get(y.level.getServer());
        eco.settlement(s.id()).hallShut = true;
        y.stock(Items.BREAD, 40);
        ConcordData.Sale sale = new ConcordData.Sale();
        sale.keep = 32;
        y.data.shop(y.dim, y.abs(MARKET)).goods.put("minecraft:bread", sale);
        y.clock(18, 0);
        VillagerRecord keeper = y.worker(), customer = y.data.villagersOf(s).get(1);
        y.staff(MARKET, keeper);
        var buyer = eco.villager(customer.id());
        for (int i = 0; i < 4; i++) buyer.purse.add(Mint.stamp(y.level, y.abs(MARKET), new ItemStack(ConcordRegistry.COPPER_COIN.get(), 64)));
        int[] bought = {0};
        y.run(until("they've bought bread", 3000, () -> buyer.larder.getOrDefault("minecraft:bread", 0) > 0 ? null
                : "nothing at home, purse " + Purses.count(buyer) + ", keeper " + WorkPlan.status(keeper.id()) + ", customer " + WorkPlan.status(customer.id())).then(() -> {
                    bought[0] = buyer.larder.get("minecraft:bread");
                    buyer.accrued = 1;
                    y.clock(5, 59); // on waking is their next sitting
                }), until("eaten at home", 1500, () -> buyer.ownMeals > 0 && buyer.hallMeals == 0 && buyer.larder.getOrDefault("minecraft:bread", 0) < bought[0] ? null
                        : "ate " + buyer.ownMeals + " of their own, " + buyer.hallMeals + " of the Hall's, at " + y.level.getDayTime() % 24000 + ", has " + buyer.larder));
    }

    /** Steak and carrots for sale: someone with a full purse is well off by their savings, takes steak home though carrots are cheaper, and what they ate is remembered. */
    @GameTest(template = Yard.TEMPLATE, batch = "market_fine_food", timeoutTicks = 5000)
    public static void aWellOffVillagerBuysTheBetterFood(GameTestHelper helper) {
        Yard y = Yard.found(helper, false, "market, better food");
        if (y == null) return;
        Yard.house(helper, 11, 0);
        helper.setBlock(SHELF, Blocks.BARREL);
        helper.setBlock(COUNTER, ConcordRegistry.MARKET_COUNTER.get().defaultBlockState().setValue(MarketCounterBlock.FACING, Direction.SOUTH));
        y.place(MARKET, ConcordRegistry.MARKET.get());
        var s = y.data.claimOwner(y.dim, ChunkPos.asLong(y.abs(MARKET))).orElseThrow();
        EconomyData eco = EconomyData.get(y.level.getServer());
        eco.settlement(s.id()).hallShut = true;
        for (var food : List.of(Items.CARROT, Items.COOKED_BEEF)) {
            y.stock(food, 40);
            ConcordData.Sale sale = new ConcordData.Sale();
            sale.keep = 32;
            y.data.shop(y.dim, y.abs(MARKET)).goods.put(Economy.id(food), sale);
        }
        y.clock(18, 0);
        VillagerRecord keeper = y.worker(), customer = y.data.villagersOf(s).get(1);
        y.staff(MARKET, keeper);
        var buyer = eco.villager(customer.id());
        double poor = Economy.finances(y.level, y.data, customer);
        for (int i = 0; i < 9; i++) buyer.purse.add(Mint.stamp(y.level, y.abs(MARKET), new ItemStack(ConcordRegistry.COPPER_COIN.get(), 64)));
        y.run(until("they've bought steak", 3000, () -> buyer.larder.getOrDefault("minecraft:cooked_beef", 0) > 0 ? null
                : "has " + buyer.larder + ", purse " + Purses.count(buyer) + ", savings " + Economy.savings(y.level, y.data, customer) + ", keeper " + WorkPlan.status(keeper.id())).then(() -> {
                    double now = Economy.finances(y.level, y.data, customer);
                    y.log("bought %s, finances %.2f from %.2f, savings %.1f days", buyer.larder, now, poor, Economy.savings(y.level, y.data, customer));
                    helper.assertTrue(now > poor, "their savings don't count: " + now + " from " + poor);
                    buyer.accrued = 1;
                    y.clock(5, 59);
                }), until("eaten and remembered", 1500, () -> buyer.fare.length > 0 && buyer.dishes.size() == buyer.fare.length && buyer.fare[0] > 0
                        && Economy.foodFactor(y.level.getServer(), customer) > dev.concord.sim.Loyalty.foodFactor(customer.meals()) ? null
                        : "remembers " + java.util.Arrays.toString(buyer.fare) + " " + buyer.dishes));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "market_body", timeoutTicks = 5000)
    public static void aMarketSellsToAVillagerPaidInCoinWithABody(GameTestHelper helper) {
        trades(helper, true, "market, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "market_unseen", timeoutTicks = 5000)
    public static void aMarketSellsToAVillagerPaidInCoinWithoutABody(GameTestHelper helper) {
        trades(helper, false, "market, unseen");
    }
}
