package dev.concord.sim.coin;

import dev.concord.sim.Market;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * An experiment, not wired to the game (the owner's ask, 2026-12-22): one settlement with a coin of its own,
 * a day at a time. Meals stay in kind. The rest of the wage is paid from the treasury in whole coins; the
 * villagers buy goods with them from the stockpile at the market's prices, which brings the coins back; the
 * mint strikes more when the treasury runs low. Prices are the game's own rule ({@link Market#scarcity}) on
 * labour hours, written in coins. Nothing sets the price level: it's what comes out.
 */
public final class Coinage {
    /** A thing villagers buy: the hours in one, and the part of their spending that goes on it. */
    public record Good(String name, double hours, double share) {
    }

    /** What a coin costs in hours: its part of the ingot, and the striking. Melted, only the metal's worth anything. */
    public record Coin(double metal, double strike) {
        public double made() {
            return metal + strike;
        }
    }

    /** How a wage of so many hours becomes coins. */
    public enum Wage {
        /** By what a coin costs to make. */
        BY_COST,
        /** By what a coin bought yesterday: pay follows prices. */
        BY_PRICES
    }

    /** What a coin counts for in the prices. */
    public enum Worth {
        /** What it costs to make, whatever happens: only the goods' own scarcity moves prices. */
        COST,
        /** That by its own scarcity: a good like any other, by {@link Market#scarcity} on days of trade. */
        GOOD,
        /** What trade makes of it: less when people can't get what they've coin for, more when wages go short, else back to its cost. */
        TRADE
    }

    /**
     * wanted: a good's demand counts what people had the coin for and couldn't get (the game's counts what was taken).
     * wage: hours' worth of coin a villager's owed a day; capacity: hours a day the settlement can put into the
     * goods; spend: the part of a purse spent in a day; wear: the part of all coins lost in a day; keep: days of
     * wages the mint keeps in the treasury.
     */
    public record Rules(int villagers, double wage, double capacity, double spend, double wear, double keep, int mintADay,
                        Wage pay, Worth worth, boolean wanted, Market.Params market) {
    }

    /** One day. level: prices against labour at what a coin costs (1: exactly that); paid: coins paid ÷ owed; bought: hours of goods a villager bought; missed: the part of what they wanted that wasn't there. */
    public record Day(double level, double paid, double bought, long treasury, long purses, long struck, long worn, long melted, double mintHours, double missed) {
    }

    private final Rules rules;
    private final Random random;
    private final List<Good> goods;
    private Coin coin;
    private final double[] stock, demand;
    private final long[] purse;
    private final double[] thrift;
    private final double[] seen;
    private long treasury, struck, worn, melted, given;
    private double level = 1, payments, worth, mintHours, missed;
    /** What the chief changes: wages times this, and whether the mint works. */
    private double generosity = 1;
    private boolean minting = true;

    public Coinage(Rules rules, Coin coin, List<Good> goods, long seed) {
        this.rules = rules;
        this.coin = coin;
        this.goods = new ArrayList<>(goods);
        this.random = new Random(seed);
        stock = new double[goods.size()];
        demand = new double[goods.size()];
        seen = new double[goods.size()];
        worth = coin.made();
        purse = new long[rules.villagers()];
        thrift = new double[rules.villagers()];
        for (int i = 0; i < stock.length; i++) {
            demand[i] = rules.villagers() * rules.wage() * goods.get(i).share() / goods.get(i).hours();
            stock[i] = seen[i] = demand[i] * rules.market().coverTarget();
        }
        for (int i = 0; i < thrift.length; i++) thrift[i] = rules.spend() * (0.6 + 0.8 * random.nextDouble());
        payments = rules.villagers() * rules.wage() / coin.made();
    }

    // ---- what a chief or the world changes ----

    public void generosity(double times) {
        generosity = times;
    }

    public void minting(boolean on) {
        minting = on;
    }

    /** Coins from nowhere, shared out among the villagers. */
    public void gift(long each) {
        for (int i = 0; i < purse.length; i++) purse[i] += each;
        given += each * purse.length;
    }

    /** This part of every purse and of the treasury is gone. */
    public void lose(double part) {
        long n = (long) (treasury * part);
        treasury -= n;
        worn += n;
        for (int i = 0; i < purse.length; i++) {
            n = (long) (purse[i] * part);
            purse[i] -= n;
            worn += n;
        }
    }

    /** Copper gets easier or harder to come by. */
    public void coin(Coin coin) {
        this.coin = coin;
    }

    /** Every good takes this many times the work it did. */
    public void work(double times) {
        goods.replaceAll(g -> new Good(g.name(), g.hours() * times, g.share()));
    }

    // ---- the books ----

    public long purses() {
        long n = 0;
        for (long p : purse) n += p;
        return n;
    }

    /** Coins that should exist, by what was struck, given and worn away. */
    public long owedByTheBooks() {
        return struck + given - worn - melted;
    }

    public long treasury() {
        return treasury;
    }

    private double scarcity(int i) {
        return Market.scarcity(seen[i], demand[i], rules.market());
    }

    /** What a coin counts for in prices, in hours. */
    private double worth() {
        double made = coin.made();
        return switch (rules.worth()) {
            case COST -> made;
            case GOOD -> made * Market.scarcity(purses() + treasury, payments, rules.market());
            case TRADE -> worth;
        };
    }

    /** A good's price: whole coins, one at least. */
    public long price(int i) {
        return Math.max(1, Math.round(goods.get(i).hours() * scarcity(i) / worth()));
    }

    // ---- a day ----

    public Day day() {
        make();
        long[] prices = new long[goods.size()];
        double asked = 0;
        for (int i = 0; i < prices.length; i++) {
            prices[i] = price(i);
            asked += goods.get(i).share() * prices[i] * coin.made() / goods.get(i).hours();
        }
        level = asked;
        double paid = pay();
        double bought = buy(prices);
        settle(paid);
        long gone = melt();
        long lost = wear();
        long made = mint();
        mintHours = made * coin.made();
        return new Day(level, paid, bought / rules.villagers(), treasury, purses(), made, lost, gone, mintHours, missed);
    }

    /** Trade moves a coin's worth: down while people go without what they could pay for, up while a short wage buys less than was owed, else a little back to its cost. */
    private void settle(double paid) {
        double made = coin.made();
        if (missed > 0.02) worth *= Math.max(0.9, 1 - missed / 2);
        else if (paid * worth / made < 0.98) worth *= 1.03;
        else worth += (made - worth) * 0.03;
    }

    /** With a coin worth less than its metal, some of what's in the purses is melted. */
    private long melt() {
        if (coin.made() / level >= coin.metal()) return 0;
        long n = 0;
        for (int i = 0; i < purse.length; i++) {
            long m = purse[i] / 10;
            purse[i] -= m;
            n += m;
        }
        melted += n;
        return n;
    }

    /** Work goes into what's short of its cover, as a workshop's Keep has it, as far as the hands the mint leaves go. */
    private void make() {
        double wanted = 0;
        double[] want = new double[stock.length];
        for (int i = 0; i < stock.length; i++) {
            want[i] = Math.max(0, demand[i] * (rules.market().coverTarget() + 0.5) - stock[i]);
            wanted += want[i] * goods.get(i).hours();
        }
        double hands = Math.max(0, rules.capacity() - mintHours), part = wanted > hands ? hands / wanted : 1;
        for (int i = 0; i < stock.length; i++) {
            stock[i] += want[i] * part;
            seen[i] = (seen[i] + stock[i]) / 2;
        }
    }

    private long bill() {
        double hours = coin.made() / (rules.pay() == Wage.BY_PRICES ? level : 1);
        return Math.round(rules.wage() * generosity / hours);
    }

    private double pay() {
        long owed = bill() * purse.length, had = treasury;
        double part = owed <= had ? 1 : had / (double) owed;
        for (int i = 0; i < purse.length; i++) {
            long n = Math.min(treasury, (long) Math.floor(bill() * part));
            purse[i] += n;
            treasury -= n;
        }
        return owed == 0 ? 1 : (had - treasury) / (double) owed;
    }

    private double buy(long[] prices) {
        List<Integer> queue = new ArrayList<>();
        for (int i = 0; i < purse.length; i++) queue.add(i);
        Collections.shuffle(queue, random);
        double[] sold = new double[stock.length], asked = new double[stock.length];
        double hours = 0, without = 0;
        long takings = 0;
        for (int v : queue) {
            double budget = purse[v] * thrift[v], left = 0;
            for (int i = 0; i < prices.length; i++) {
                left += budget * goods.get(i).share();
                // What it won't quite stretch to is bought as often as it would be over the days.
                double units = left / prices[i];
                long n = (long) Math.floor(units + random.nextDouble());
                n = Math.min(n, purse[v] / prices[i]);
                asked[i] += n;
                long there = Math.min(n, (long) Math.floor(stock[i]));
                without += (n - there) * goods.get(i).hours();
                n = there;
                purse[v] -= n * prices[i];
                takings += n * prices[i];
                left -= n * prices[i];
                stock[i] -= n;
                sold[i] += n;
                hours += n * goods.get(i).hours();
            }
        }
        treasury += takings;
        missed = hours + without > 0 ? without / (hours + without) : 0;
        for (int i = 0; i < sold.length; i++) {
            demand[i] = Market.blend(demand[i], rules.wanted() ? asked[i] : sold[i], 0.3, false);
            seen[i] = (seen[i] + stock[i]) / 2; // the day's average, as the market judges by
        }
        payments = Market.blend(payments, takings, 0.3, false);
        return hours;
    }

    private long wear() {
        long lost = 0;
        for (int i = 0; i < purse.length; i++) {
            long n = Math.min(purse[i], (long) Math.floor(purse[i] * rules.wear() + random.nextDouble()));
            purse[i] -= n;
            lost += n;
        }
        long n = Math.min(treasury, (long) Math.floor(treasury * rules.wear() + random.nextDouble()));
        treasury -= n;
        lost += n;
        worn += lost;
        return lost;
    }

    private long mint() {
        if (!minting) return 0;
        long n = Math.max(0, Math.min(rules.mintADay(), Math.round(rules.keep() * bill() * purse.length) - treasury));
        treasury += n;
        struck += n;
        return n;
    }
}
