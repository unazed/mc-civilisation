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
import dev.concord.settlement.WorkPlan;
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
        y.stock(Items.CANDLE, 10);
        Container barrel = helper.getBlockEntity(Yard.BARRELS.get(1));
        barrel.setItem(0, Mint.stamp(y.level, y.abs(MARKET), new ItemStack(ConcordRegistry.COPPER_COIN.get(), 40)));
        ConcordData.Sale sale = new ConcordData.Sale();
        sale.keep = 8;
        y.data.shop(y.dim, y.abs(MARKET)).goods.put("minecraft:candle", sale);
        se.coinWorth = Economy.labour(y.level, eco.colony(s.colonyId()), "minecraft:candle"); // a coin a candle
        // Six in the evening: the shopkeeper's later day has hours to go, and everyone else is off.
        y.clock(18, 0);
        VillagerRecord keeper = y.worker(), customer = y.data.villagersOf(s).get(1);
        y.staff(MARKET, keeper);
        se.coinWages.put("shopkeeper", 5);
        Container shelf = helper.getBlockEntity(SHELF);
        y.run(until("the shelf's filled to what's kept", 1600, () -> {
            String e = y.embodied(keeper);
            if (e != null) return e;
            int n = shelf.countItem(Items.CANDLE);
            return n == 8 ? null : n + " on the shelf, " + y.stocked(Items.CANDLE) + " in stock, status " + WorkPlan.status(keeper.id());
        }).then(() -> se.day += 9), until("paid in coin", 200, () -> {
            int n = Purses.count(eco.villager(keeper.id()));
            return n == 5 && y.stocked(ConcordRegistry.COPPER_COIN.get()) == 35 ? null : n + " in the purse, " + y.stocked(ConcordRegistry.COPPER_COIN.get()) + " in the treasury";
        }).then(() -> eco.villager(customer.id()).purse.add(Mint.stamp(y.level, y.abs(MARKET), new ItemStack(ConcordRegistry.COPPER_COIN.get(), 20)))),
                until("the customer's bought", 3000, () -> {
                    int left = Purses.count(eco.villager(customer.id())), spent = 20 - left, stocked = y.stocked(ConcordRegistry.COPPER_COIN.get());
                    ConcordData.Shop shop = y.data.shopOf(y.dim, y.abs(MARKET));
                    return spent > 0 && stocked == 35 + spent && shop.coins == spent && shop.customers == 1 && shop.goods.get("minecraft:candle").sold > 0 ? null
                            : left + " left in the purse, " + stocked + " in the treasury, took " + shop.coins + " of " + shop.customers + ", shelf " + shelf.countItem(Items.CANDLE)
                            + ", at " + y.level.getDayTime() % 24000 + ", keeper " + WorkPlan.status(keeper.id()) + ", customer " + WorkPlan.status(customer.id());
                }));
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
