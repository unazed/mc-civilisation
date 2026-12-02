package dev.concord.sim.chains;

import dev.concord.sim.forecast.Scenario;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChainsTest {
    private static final String WHEAT = "minecraft:wheat", FLOUR = "concord:flour", BREAD = "minecraft:bread", CAKE = "x:cake",
            LOG = "minecraft:oak_log", CHARCOAL = "minecraft:charcoal", BRAN = "concord:bran";

    private static Scenario.Item item(double points, double base) {
        return new Scenario.Item(points, 1, 64, points > 0, base, List.of());
    }

    private static final Map<String, Scenario.Item> ITEMS = Map.of(WHEAT, item(0, 0.1), BREAD, item(5, 0.5), LOG, item(0, 0.1));

    private static Chains.Amount of(String item, double count) {
        return new Chains.Amount(item, count);
    }

    private static Chains.Step step(String structure, String status, double hours, List<Chains.Amount> in, List<Chains.Amount> out) {
        return new Chains.Step(structure, null, status, hours, in, out);
    }

    private static Chains chains(List<Chains.Step> steps) {
        Map<String, Chains.Source> sources = new LinkedHashMap<>();
        sources.put(WHEAT, new Chains.Source("Farm", "growing", "built", null, null));
        sources.put(LOG, new Chains.Source("Woodcutter", "felling", "planned", "Fuel", 0.2));
        Map<String, Chains.Good> goods = Map.of(LOG, new Chains.Good("Wood", null, null), CAKE, new Chains.Good("Cake", 14.0, null));
        return new Chains(new Chains.Spec("tables.json", goods, sources, steps), ITEMS, 5);
    }

    private static List<Chains.Step> bread() {
        List<Chains.Step> steps = new ArrayList<>();
        steps.add(step("Quern", "built", 0.02, List.of(of(WHEAT, 1)), List.of(of(FLOUR, 1), of(BRAN, 1))));
        steps.add(step("Bakery", "built", 0.05, List.of(of(FLOUR, 3), of(CHARCOAL, 0.125)), List.of(of(BREAD, 1))));
        steps.add(step("Charcoal kiln", "planned", 0.04, List.of(of(LOG, 1)), List.of(of(CHARCOAL, 2))));
        return steps;
    }

    @Test
    void aPathCarriesItsYieldAndWorth() {
        Chains c = chains(bread());
        assertEquals(2, c.chains().size());
        Chains.Chain wheat = c.chains().get(0);
        assertEquals("wheat", wheat.id());
        Chains.Path p = wheat.paths().get(0);
        assertEquals(BREAD, p.leaf());
        assertEquals(1 / 3.0, p.yield(), 1e-9);
        assertEquals(0, c.meals(WHEAT), 0);
        assertEquals(1, c.meals(BREAD), 0);
        assertTrue(c.food(wheat));
        assertEquals("Food", c.group(wheat));
    }

    @Test
    void labourSplitsByWorkAndAddsUp() {
        Chains c = chains(bread());
        Chains.Path p = c.chains().get(0).paths().get(0);
        double charcoal = (0.2 + 0.04) / 2;
        assertEquals(charcoal, c.labour(CHARCOAL), 1e-9);
        assertEquals(List.of("growing", "quern", "bakery", "charcoal"), List.copyOf(p.labour().keySet()));
        assertEquals(0.3, p.labour().get("growing"), 1e-9);
        assertEquals(0.06, p.labour().get("quern"), 1e-9);
        assertEquals(0.05, p.labour().get("bakery"), 1e-9);
        assertEquals(0.125 * charcoal, p.labour().get("charcoal"), 1e-9);
        assertEquals(c.labour(BREAD), p.hours(), 1e-9);
        Chains.Path wood = c.chains().get(1).paths().get(0);
        assertEquals(2, wood.yield(), 0);
        assertEquals(0.1, wood.labour().get("felling"), 1e-9);
        assertEquals(0.02, wood.labour().get("charcoal kiln"), 1e-9);
        assertEquals(charcoal, wood.hours(), 1e-9);
    }

    @Test
    void byproductsAreFreeAndSourcesSetRawHours() {
        Chains c = chains(bread());
        assertEquals(0, c.labour(BRAN), 0);
        assertEquals(0.1, c.labour(WHEAT), 0);
        assertEquals(0.2, c.labour(LOG), 0);
        assertEquals(0, c.labour("minecraft:egg"), 0);
    }

    @Test
    void aGoodWithTwoUsesBranches() {
        List<Chains.Step> steps = bread();
        steps.add(step("Bakery", "planned", 0.2, List.of(of(FLOUR, 3), of("minecraft:egg", 1)), List.of(of(CAKE, 1))));
        Chains c = chains(steps);
        Chains.Chain wheat = c.chains().get(0);
        assertEquals(2, wheat.paths().size());
        assertEquals(CAKE, wheat.paths().get(1).leaf());
        assertEquals(2.8, c.meals(CAKE), 1e-9);
        assertFalse(c.planned(wheat));
        assertTrue(c.planned(CAKE));
        assertFalse(c.planned(BREAD));
    }

    @Test
    void sharedInputsLinkChains() {
        Chains c = chains(bread());
        Chains.Chain wood = c.chains().get(1);
        assertEquals("wood", wood.id());
        assertEquals("Fuel", c.group(wood));
        assertTrue(c.planned(wood));
        assertEquals("wood", c.chainOf(CHARCOAL));
        assertEquals("wheat", c.chainOf(FLOUR));
        assertNull(c.chainOf("minecraft:egg"));
        assertEquals(List.of(new Chains.Use("Bakery", "wheat")), c.usedBy(wood));
        assertEquals(List.of(), c.usedBy(c.chains().get(0)));
    }

    @Test
    void aChainsOwnStepsAreNotItsUsers() {
        List<Chains.Step> steps = bread();
        steps.add(step("Bakery", "built", 0.05, List.of(of(FLOUR, 3), of(WHEAT, 1)), List.of(of("x:seeded_loaf", 1))));
        Chains c = chains(steps);
        assertEquals(List.of(), c.usedBy(c.chains().get(0)));
    }

    @Test
    void aLoopEnds() {
        List<Chains.Step> steps = new ArrayList<>();
        steps.add(step("Quern", "built", 0.02, List.of(of(WHEAT, 1)), List.of(of(FLOUR, 1))));
        steps.add(step("Press", "built", 0.01, List.of(of(FLOUR, 1)), List.of(of("x:block", 1))));
        steps.add(step("Press", "built", 0.01, List.of(of("x:block", 1)), List.of(of(FLOUR, 1))));
        Chains c = chains(steps);
        assertEquals(1, c.chains().size());
        assertTrue(Double.isFinite(c.labour(FLOUR)));
        assertFalse(c.chains().get(0).paths().isEmpty());
    }

    @Test
    void aByproductWorkedFurtherStartsAChainInItsMakersGroup() {
        List<Chains.Step> steps = new ArrayList<>(bread());
        steps.add(step("Mill", "planned", 0.1, List.of(of(BRAN, 2)), List.of(of("x:feed", 1))));
        Chains c = chains(steps);
        Chains.Chain bran = c.chains().stream().filter(ch -> ch.raw().equals(BRAN)).findFirst().orElseThrow();
        assertEquals("Food", c.group(bran));
        assertEquals(0, c.labour(BRAN), 0);
        assertEquals("x:feed", bran.paths().get(0).leaf());
        assertTrue(ChainsPage.html(c, "t").contains("from Quern"));
    }

    @Test
    void aMinedGoodStaysRawWhenAStepAlsoGivesItOff() {
        List<Chains.Step> steps = new ArrayList<>(bread());
        steps.add(step("Roaster", "planned", 0.1, List.of(of(LOG, 1)), List.of(of(CHARCOAL, 1), of(WHEAT, 0.5))));
        Chains c = chains(steps);
        assertEquals(0.1, c.labour(WHEAT), 1e-9);
        assertFalse(c.planned(WHEAT));
        assertTrue(c.chains().stream().anyMatch(ch -> ch.raw().equals(WHEAT)));
    }

    @Test
    void aStepNeedsAmounts() {
        assertThrows(IllegalArgumentException.class, () -> chains(List.of(step("Quern", "built", 0, List.of(), List.of(of(FLOUR, 1))))));
        assertThrows(IllegalArgumentException.class, () -> chains(List.of(step("Quern", "built", 0, List.of(of(WHEAT, 0)), List.of(of(FLOUR, 1))))));
    }

    @Test
    void thePageShowsWorthLinksAndStatus() {
        String html = ChainsPage.html(chains(bread()), "chains.json");
        assertTrue(html.contains("<section class=\"chain\" id=\"wheat\" data-group=\"Food\" data-planned=\"0\""));
        assertTrue(html.contains("<section class=\"chain planned\" id=\"wood\" data-group=\"Fuel\" data-planned=\"1\""));
        assertTrue(html.contains("0 → 0.33"));
        assertTrue(html.contains("<a class=\"shared\" href=\"#wood\">⅛ charcoal</a>"));
        assertTrue(html.contains("<a class=\"use\" href=\"#wheat\">Bakery</a>"));
        assertTrue(html.contains("1 wheat → 1 flour + 1 bran"));
        assertTrue(html.contains("<div class=\"good out\"><div class=\"n\">Bread</div><div class=\"m\">1 meal</div>"));
        assertTrue(html.contains("generated from chains.json · 2 chains"));
    }

    @Test
    void numbersReadPlainly() {
        assertEquals("0.33", ChainsPage.num(1 / 3.0));
        assertEquals("1", ChainsPage.num(1));
        assertEquals("0", ChainsPage.num(0));
        assertEquals("1 meal", ChainsPage.meals(1));
        assertEquals("0.1 meals", ChainsPage.meals(0.1));
        assertEquals("0.30 h", ChainsPage.hours(0.3));
        assertEquals("⅛", ChainsPage.count(0.125));
        assertEquals("3", ChainsPage.count(3));
        assertEquals("1.5", ChainsPage.count(1.5));
        assertEquals("a &lt;b&gt; &amp; &quot;c&quot;", ChainsPage.esc("a <b> & \"c\""));
    }

    /** docs/chains.html is the page docs/chains.json makes: run gradlew chains after changing either. */
    @Test
    void theCommittedPageIsCurrent() throws IOException {
        Path file = Path.of("docs/chains.json");
        Chains c = ChainsMain.read(file);
        assertFalse(c.chains().isEmpty());
        String page = Files.readString(Path.of("docs/chains.html"), StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertTrue(ChainsPage.html(c, "chains.json").equals(page), "docs/chains.html is out of date: run gradlew chains");
    }
}
