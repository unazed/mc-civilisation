package dev.concord.sim.coin;

import org.junit.jupiter.api.Test;

import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the experiment showed (economy.md), over a few seeds. {@link CoinageRun} prints it all. */
class CoinageTest {
    private static final BiConsumer<Coinage, Integer> NOTHING = (c, d) -> { };

    /** Days 251 to 300 on average: prices, and hours of goods a villager buys. Something happens on day 200. */
    private static double[] late(Coinage.Wage pay, Coinage.Worth worth, BiConsumer<Coinage, Integer> chief) {
        double level = 0, bought = 0;
        int seeds = 5;
        for (int s = 0; s < seeds; s++) {
            Coinage c = new Coinage(CoinageRun.rules(pay, worth, true), CoinageRun.COPPER, CoinageRun.GOODS, s);
            for (int d = 1; d <= 300; d++) {
                chief.accept(c, d);
                Coinage.Day x = c.day();
                assertEquals(c.owedByTheBooks(), c.treasury() + c.purses(), "coins on day " + d);
                if (d <= 250) continue;
                level += x.level() / 50 / seeds;
                bought += x.bought() / 50 / seeds;
            }
        }
        return new double[]{level, bought};
    }

    @Test
    void leftAlonePricesSettleAtTheLabourInThings() {
        for (Coinage.Worth w : Coinage.Worth.values()) for (Coinage.Wage p : Coinage.Wage.values()) {
            assertEquals(1, late(p, w, NOTHING)[0], 0.1, w + " " + p);
        }
    }

    /** With the coin's worth fixed at its cost nothing gets cheaper when coins run short: people go without. Set by trade, prices fall and they buy nearly as before. */
    @Test
    void withFewCoinsPricesFallOnlyIfTradeSetsTheCoinsWorth() {
        BiConsumer<Coinage, Integer> shortage = (c, d) -> {
            if (d != 200) return;
            c.lose(0.8);
            c.minting(false);
        };
        double[] cost = late(Coinage.Wage.BY_COST, Coinage.Worth.COST, shortage), trade = late(Coinage.Wage.BY_COST, Coinage.Worth.TRADE, shortage);
        assertTrue(cost[0] > 0.8 && cost[1] < 0.4, cost[0] + " " + cost[1]);
        assertTrue(trade[0] < 0.5 && trade[1] > 0.8, trade[0] + " " + trade[1]);
    }

    /** A month of paying four times over passes, unless wages chase prices: then it feeds itself. */
    @Test
    void overspendingPassesUnlessWagesFollowPrices() {
        BiConsumer<Coinage, Integer> month = (c, d) -> {
            if (d == 200) c.generosity(4);
            if (d == 230) c.generosity(1);
        };
        double fixed = late(Coinage.Wage.BY_COST, Coinage.Worth.TRADE, month)[0], chasing = late(Coinage.Wage.BY_PRICES, Coinage.Worth.TRADE, month)[0];
        assertTrue(fixed < 1.5, "" + fixed);
        assertTrue(chasing > 5, "" + chasing);
    }
}
