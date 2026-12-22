package dev.concord.sim.coin;

import dev.concord.sim.Market;

import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/** Prints what the coin does in a few settlements: run its main. Not a test. */
final class CoinageRun {
    static final Coinage.Coin COPPER = new Coinage.Coin(0.59 / 20, 0.01);
    static final List<Coinage.Good> GOODS = List.of(new Coinage.Good("candle", 0.12, 0.3), new Coinage.Good("pie", 0.3, 0.4), new Coinage.Good("pot", 0.8, 0.3));
    static final Market.Params MARKET = new Market.Params(3, 0.5, 0.5, 3);

    static Coinage.Rules rules(Coinage.Wage pay, Coinage.Worth worth, boolean wanted) {
        return new Coinage.Rules(20, 1.2, 40, 0.5, 0.001, 2, 800, pay, worth, wanted, MARKET);
    }

    record Case(String name, BiConsumer<Coinage, Integer> chief) {
    }

    static final List<Case> CASES = List.of(
            new Case("nothing touched", (c, d) -> { }),
            new Case("one gift of 60 each, d200", (c, d) -> { if (d == 200) c.gift(60); }),
            new Case("wages x2 from d200", (c, d) -> { if (d == 200) c.generosity(2); }),
            new Case("wages x4 from d200", (c, d) -> { if (d == 200) c.generosity(4); }),
            new Case("wages x10 from d200", (c, d) -> { if (d == 200) c.generosity(10); }),
            new Case("mint shut from d200", (c, d) -> { if (d == 200) c.minting(false); }),
            new Case("wages x4 for 30 days", (c, d) -> { if (d == 200) c.generosity(4); if (d == 230) c.generosity(1); }),
            new Case("80% of coins gone, mint shut", (c, d) -> { if (d == 200) { c.lose(0.8); c.minting(false); } }),
            new Case("80% of coins gone, mint on", (c, d) -> { if (d == 200) c.lose(0.8); }),
            new Case("goods take 1/2 the work d200", (c, d) -> { if (d == 200) c.work(0.5); }),
            new Case("copper x3 the work d200", (c, d) -> { if (d == 200) c.coin(new Coinage.Coin(COPPER.metal() * 3, 0.01)); }));

    public static void main(String[] args) {
        for (Coinage.Worth worth : Coinage.Worth.values()) for (boolean wanted : new boolean[]{false, true}) for (Coinage.Wage pay : Coinage.Wage.values()) {
            if (worth != Coinage.Worth.COST && !wanted) continue;
            System.out.println("\n== coin worth " + worth + ", demand is what's " + (wanted ? "wanted" : "taken") + ", wages " + pay);
            System.out.printf("%-30s %8s %8s %8s %8s | %6s %6s %6s %7s %7s %7s%n", "level at day", "20", "199", "205", "230", "300", "low", "high", "paid", "bought", "missed");
            for (Case k : CASES) {
                double[] at = new double[5];
                int[] days = {20, 199, 205, 230, 300};
                double low = 9e9, high = 0, paid = 0, bought = 0, cover = 0, mint = 0;
                long tr = 0, pu = 0;
                int seeds = 20;
                for (int s = 0; s < seeds; s++) {
                    Coinage c = new Coinage(rules(pay, worth, wanted), COPPER, GOODS, s);
                    for (int d = 1; d <= 600; d++) {
                        k.chief().accept(c, d);
                        Coinage.Day x = c.day();
                        if (c.treasury() + c.purses() != c.owedByTheBooks()) throw new IllegalStateException("coins lost on day " + d);
                        for (int i = 0; i < 5; i++) if (days[i] == d) at[i] += x.level() / seeds;
                        if (d > 500) {
                            low = Math.min(low, x.level());
                            high = Math.max(high, x.level());
                            paid += x.paid() / 100 / seeds;
                            bought += x.bought() / 100 / seeds;
                            cover += x.missed() / 100 / seeds;
                            mint += x.mintHours() / 100 / seeds;
                            tr += x.treasury();
                            pu += x.purses();
                        }
                    }
                }
                System.out.printf(Locale.ROOT, "%-30s %8.2f %8.2f %8.2f %8.2f | %6.2f %6.2f %6.2f %7.2f %7.2f %7.2f  treasury %d purses %d mint %.2f h/d%n", k.name(),
                        at[0], at[1], at[2], at[3], at[4], low, high, paid, bought, cover, tr / 100 / seeds, pu / 100 / seeds, mint);
            }
        }
    }
}
