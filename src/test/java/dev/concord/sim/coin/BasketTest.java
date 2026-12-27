package dev.concord.sim.coin;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BasketTest {
    private static Basket.Good good(String id, int coins, int units, int shelf) {
        return new Basket.Good(id, 1, 0.1, new Prices.Tag(coins, units), shelf);
    }

    @Test
    void aPriceIsWholeCoinsOrABundle() {
        assertEquals(new Prices.Tag(3, 1), Prices.tag(0.12, 1, 0.04));
        assertEquals(new Prices.Tag(6, 1), Prices.tag(0.12, 2, 0.04));
        assertEquals(new Prices.Tag(1, 4), Prices.tag(0.01, 1, 0.04));
        assertEquals(new Prices.Tag(1, Prices.BUNDLE), Prices.tag(0, 1, 0.04));
    }

    @Test
    void aCoinIsWorthLessWhenPeopleGoWithoutAndMoreWhenWagesAreShort() {
        assertTrue(Prices.worth(0.04, 0.04, 0.5, 1) < 0.04);
        assertTrue(Prices.worth(0.04, 0.04, 0, 0.5) > 0.04);
        double w = 0.01;
        for (int d = 0; d < 300; d++) w = Prices.worth(w, 0.04, 0, 1);
        assertEquals(0.04, w, 0.002);
    }

    /** Never more than's on the shelf or in the purse, in whole bundles; what wasn't there is still counted as wanted. */
    @Test
    void theyBuyWhatThePurseAndTheShelfAllow() {
        List<Basket.Line> l = Basket.shop(List.of(good("bread", 2, 1, 3), good("carrot", 1, 4, 100), good("pot", 50, 1, 9)), 20, 1, () -> 0);
        assertEquals(3, l.get(0).got() + 0);
        assertEquals(3, l.get(0).wanted());
        assertEquals(2, l.size(), "a pot's out of reach: " + l);
        assertEquals(0, l.get(1).got() % 4);
        List<Basket.Line> bare = Basket.shop(List.of(good("bread", 2, 1, 0)), 20, 0.5, () -> 0);
        assertEquals(new Basket.Line("bread", 5, 0, 0), bare.get(0));
    }

    private static Basket.Good food(String id, int coins, int units, int shelf, double meals) {
        return new Basket.Good(id, 1, 0.1, new Prices.Tag(coins, units), shelf, meals, Basket.MOST);
    }

    /** Food comes before anything else, the whole purse if need be: some of each, more of the cheap, never much over. */
    @Test
    void foodComesFirst() {
        List<Basket.Good> goods = List.of(good("pot", 1, 1, 9), food("bread", 4, 1, 50, 1), food("carrot", 1, 1, 50, 0.5));
        List<Basket.Line> l = Basket.shop(goods, 6, 1000, 0, () -> 0);
        double meals = 0;
        for (Basket.Line x : l) meals += x.got() * (x.id().equals("bread") ? 1 : 0.5);
        assertTrue(meals >= 6 && meals <= 7, "" + l);
        assertTrue(l.stream().anyMatch(x -> x.id().equals("bread")) && l.stream().anyMatch(x -> x.id().equals("carrot")), "" + l);
        int coins = Basket.shop(goods, 6, 10, 1, () -> 0).stream().mapToInt(Basket.Line::coins).sum();
        assertTrue(coins <= 10 && coins >= 9, "" + coins);
        List<Basket.Line> bare = Basket.shop(List.of(food("bread", 4, 1, 2, 1)), 6, 100, 0, () -> 0);
        assertEquals(new Basket.Line("bread", 6, 2, 8), bare.get(0));
    }

    private static double steaks(double ease, long purse) {
        Basket.Good carrot = new Basket.Good("carrot", 1, 0.1, new Prices.Tag(1, 1), 90, 0.5, Basket.MOST, 0.2), steak = new Basket.Good("steak", 1, 0.5, new Prices.Tag(8, 1), 90, 1, Basket.MOST, 1.5);
        double meals = 0, steaks = 0;
        for (Basket.Line l : Basket.shop(List.of(steak, carrot), 6, purse, 0, ease, () -> 0.5)) {
            meals += l.got() * (l.id().equals("steak") ? 1 : 0.5);
            if (l.id().equals("steak")) steaks = l.got();
        }
        assertTrue(meals >= 6, "ease " + ease + ", purse " + purse + ": " + meals + " meals");
        return steaks;
    }

    /** The better off buy more of the good food, dear as it is; but never so much they can't fill up. */
    @Test
    void thoseWithMoneyToSparePickWhatsGood() {
        assertTrue(steaks(0, 1000) <= steaks(0.5, 1000) && steaks(0.5, 1000) < steaks(1, 1000) && steaks(1, 1000) >= 4, steaks(0, 1000) + " " + steaks(0.5, 1000) + " " + steaks(1, 1000));
        assertEquals(0, steaks(1, 12), "just the price of six meals of carrots");
        assertTrue(steaks(1, 20) >= 1);
    }

    /** The near market if it's not much dearer, the far one if it is; neither if the walk's the bigger cost. */
    @Test
    void theyCountTheWalk() {
        List<Basket.Good> dear = List.of(good("bread", 5, 1, 9)), cheap = List.of(good("bread", 1, 1, 9)), bitDear = List.of(good("bread", 11, 1, 9)),
                bitCheap = List.of(good("bread", 10, 1, 9));
        assertEquals(1, Basket.cheapest(List.of(new Basket.Stall(dear, 1), new Basket.Stall(cheap, 6)), 20));
        assertEquals(0, Basket.cheapest(List.of(new Basket.Stall(bitDear, 1), new Basket.Stall(bitCheap, 6)), 20));
        assertEquals(-1, Basket.cheapest(List.of(new Basket.Stall(cheap, 30)), 20));
        assertEquals(-1, Basket.cheapest(List.of(new Basket.Stall(List.of(good("bread", 1, 1, 0)), 1)), 20));
    }
}
