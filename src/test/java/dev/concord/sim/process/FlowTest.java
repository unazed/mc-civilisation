package dev.concord.sim.process;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowTest {
    private static Recipe r(String id, String machine, String in, double nIn, String out, double nOut, String kind, double amount) {
        return Recipe.parse(id, "{\"machine\": \"" + machine + "\", \"inputs\": [{\"item\": \"" + in + "\", \"count\": " + nIn + "}],"
                + " \"outputs\": [{\"item\": \"" + out + "\", \"count\": " + nOut + "}], \"effort\": {\"kind\": \"" + kind + "\", \"amount\": " + amount + "}}");
    }

    private static final Recipe MILL = r("c:milling", "quern", "wheat", 1, "flour", 1, "worker", 0.02); // 50 an hour
    private static final Recipe BAKE = r("c:baking", "oven", "flour", 3, "bread", 1, "heat", 200); // at 80 W, 20 an hour, 60 flour

    @Test
    void aQuernFeedsAnOvenThatWantsMore() {
        Flow.Result f = Flow.of(List.of(new Flow.Machine("quern", List.of(MILL), 0), new Flow.Machine("oven", List.of(BAKE), 80)), Set.of("wheat"));
        assertEquals(2, f.groups().size());
        Flow.Edge flour = f.edges().stream().filter(e -> e.item().equals("flour") && e.to().startsWith("oven")).findFirst().orElseThrow();
        assertEquals(Flow.State.STARVED, flour.state());
        assertEquals(50, flour.rate(), 1e-9);
        Flow.Group oven = f.groups().stream().filter(g -> g.type().equals("oven")).findFirst().orElseThrow();
        assertEquals(50 / 3.0, oven.running(), 1e-9);
        assertTrue(f.problems().get(0).startsWith("short:flour:"));
        assertEquals("bread", f.exports().get(0).item());
    }

    @Test
    void twoQuernsOversupplyOneOvenAndTheRestLeaves() {
        Flow.Result f = Flow.of(List.of(new Flow.Machine("quern", List.of(MILL), 0), new Flow.Machine("quern", List.of(MILL), 0),
                new Flow.Machine("oven", List.of(BAKE), 80)), Set.of("wheat"));
        Flow.Edge flour = f.edges().stream().filter(e -> e.item().equals("flour") && e.to().startsWith("oven")).findFirst().orElseThrow();
        assertEquals(Flow.State.OVER, flour.state());
        assertEquals(60, flour.rate(), 1e-9);
        double leaving = f.exports().stream().filter(e -> e.item().equals("flour")).findFirst().orElseThrow().rate();
        assertEquals(40, leaving, 1e-9);
    }

    @Test
    void aMachineRunsWhatItsImportsAllow() {
        Recipe quartz = r("c:a_quartz", "stamps", "quartz", 1, "sand", 1, "rotation", 1000);
        Recipe tin = r("c:b_tin", "stamps", "cassiterite", 1, "crushed", 1, "rotation", 1000);
        Flow.Result f = Flow.of(List.of(new Flow.Machine("stamps", List.of(quartz, tin), 2000)), Set.of("cassiterite"));
        assertEquals("c:b_tin", f.groups().get(0).recipe().id());
        assertEquals(100, f.groups().get(0).capacity(), 1e-9); // 2 kW for 50 s a game hour, 1 kJ a batch
    }

    @Test
    void nothingToRunIsIdleAndAMissingImportSaysSo() {
        Flow.Result f = Flow.of(List.of(new Flow.Machine("quern", List.of(MILL), 0)), Set.of());
        assertEquals("c:milling", f.groups().get(0).recipe().id());
        assertEquals(0, f.groups().get(0).running(), 1e-9);
        assertTrue(f.problems().contains("missing:wheat"));
        assertTrue(f.problems().contains("idle:quern"));
    }

    @Test
    void aPlannedImportIsTheSupplyWhateverTheStock() {
        Flow.Result f = Flow.of(List.of(new Flow.Machine("quern", List.of(MILL), 0), new Flow.Machine("quern", List.of(MILL), 0),
                new Flow.Machine("oven", List.of(BAKE), 80)), Set.of(), java.util.Map.of("wheat", 30.0));
        Flow.Edge wheat = f.edges().stream().filter(e -> e.item().equals("wheat")).findFirst().orElseThrow();
        assertEquals(Flow.State.STARVED, wheat.state()); // two querns want 100
        Flow.Edge flour = f.edges().stream().filter(e -> e.item().equals("flour") && e.to().startsWith("oven")).findFirst().orElseThrow();
        assertEquals(30, flour.rate(), 1e-9);
        assertEquals(Flow.State.STARVED, flour.state());
        assertEquals(3, f.machineGroups().size());
        assertEquals(f.machineGroups().get(0), f.machineGroups().get(1));
    }

    @Test
    void aPlanPastWhatTheMachinesTakeIsOversupply() {
        Flow.Result f = Flow.of(List.of(new Flow.Machine("oven", List.of(BAKE), 80)), Set.of(), java.util.Map.of("flour", 200.0));
        Flow.Edge flour = f.edges().stream().filter(e -> e.item().equals("flour")).findFirst().orElseThrow();
        assertEquals(Flow.State.OVER, flour.state());
        assertEquals(60, flour.rate(), 1e-9); // one oven takes 60 an hour however much comes
    }

    @Test
    void aFireboxBurnsFuelAsAnImport() {
        Recipe burning = r("c:burning", "firebox", "x", 0, "ash", 0.1, "burn", 1);
        burning = new Recipe(burning.id(), burning.machine(), List.of(), burning.outputs(), burning.effort());
        // 2 g/s of a 0.5 kg fuel: 100 g a game hour, 0.2 items.
        Flow.Result f = Flow.of(List.of(new Flow.Machine("firebox", List.of(burning), 0.002, "coal", 0.5)), Set.of("coal"));
        Flow.Edge coal = f.edges().stream().filter(e -> e.item().equals("coal")).findFirst().orElseThrow();
        assertEquals(0.002 * 50 / 0.5, coal.rate(), 1e-9);
        Flow.Result none = Flow.of(List.of(new Flow.Machine("firebox", List.of(burning), 0.002, "coal", 0.5)), Set.of());
        assertTrue(none.problems().contains("missing:coal"));
    }

    @Test
    void aPinnedRecipeRunsWhateverElseCouldBeHad() {
        Recipe quartz = r("c:a_quartz", "stamps", "quartz", 1, "sand", 1, "rotation", 1000);
        Recipe tin = r("c:b_tin", "stamps", "cassiterite", 1, "crushed", 1, "rotation", 1000);
        Flow.Result f = Flow.of(List.of(new Flow.Machine("stamps", List.of(quartz, tin), 2000).pin("c:a_quartz")), Set.of("cassiterite"));
        assertEquals("c:a_quartz", f.groups().get(0).recipe().id());
        assertTrue(f.problems().contains("missing:quartz"));
    }

    @Test
    void aForgeLeftToItselfHeatsWhatTheAnvilIsToldToMake() {
        Recipe hotBronze = r("c:heating_bronze", "forge", "bronze", 1, "bronze billet", 1, "heat", 1000), hotBloom = r("c:heating_iron", "forge", "bloom", 1, "hot bloom", 1, "heat", 1000);
        Recipe pick = r("c:forging_bronze", "anvil", "bronze billet", 1, "pick", 1, "worker", 0.1), hammer = r("c:hammering", "anvil", "hot bloom", 1, "iron", 1, "worker", 0.1);
        Flow.Machine forge = new Flow.Machine("forge", List.of(hotBronze, hotBloom), 100), anvil = new Flow.Machine("anvil", List.of(pick, hammer), 0);
        // Bronze is in stock and comes first by id; the anvil's pick decides, blooms in stock or not.
        for (Set<String> stock : List.of(Set.of("bronze", "bloom"), Set.of("bronze"))) {
            Flow.Result f = Flow.of(List.of(forge, anvil.pin("c:hammering")), stock);
            assertTrue(f.groups().stream().anyMatch(g -> g.recipe().id().equals("c:heating_iron")), f.groups().toString());
            assertTrue(f.imports().stream().noneMatch(i -> i.item().equals("bronze")), f.imports().toString());
        }
        // Two forges for two anvils on different metals: one each.
        Flow.Result two = Flow.of(List.of(forge, forge, anvil.pin("c:hammering"), anvil.pin("c:forging_bronze")), Set.of("bronze", "bloom"));
        assertEquals(4, two.groups().size(), two.groups().toString());
        // Nothing picked: by what's in stock, as ever.
        assertTrue(Flow.of(List.of(forge, anvil), Set.of("bloom")).groups().stream().anyMatch(g -> g.recipe().id().equals("c:hammering")));
    }

    @Test
    void theChiefsLinesAreTheOnlyWayGoodsGo() {
        List<Flow.Machine> ms = List.of(new Flow.Machine("quern", List.of(MILL), 0), new Flow.Machine("oven", List.of(BAKE), 80));
        String quern = "quern|c:milling", oven = "oven|c:baking";
        // Wheat in, but the flour not taken to the oven: it all leaves, and the oven stands.
        Flow.Result f = Flow.of(ms, Set.of("wheat"), java.util.Map.of(), List.of(new Flow.Line("in:wheat", quern, "wheat")));
        assertEquals(50, f.exports().stream().filter(e -> e.item().equals("flour")).findFirst().orElseThrow().rate(), 1e-9);
        Flow.Group o = f.groups().stream().filter(g -> g.id().equals(oven)).findFirst().orElseThrow();
        assertEquals(0, o.running(), 1e-9);
        assertTrue(f.problems().contains("unlinked:flour"));
        // No line in for the wheat: it isn't an import (nobody fetches it), and the quern stands.
        Flow.Result g = Flow.of(ms, Set.of("wheat"), java.util.Map.of(), List.of(new Flow.Line(quern, oven, "flour")));
        assertTrue(g.imports().isEmpty());
        assertEquals(List.of("wheat"), g.unlinked());
        assertEquals(0, g.groups().stream().filter(x -> x.id().equals(quern)).findFirst().orElseThrow().running(), 1e-9);
        // Both: as left to itself.
        Flow.Result h = Flow.of(ms, Set.of("wheat"), java.util.Map.of(),
                List.of(new Flow.Line("in:wheat", quern, "wheat"), new Flow.Line(quern, oven, "flour")));
        Flow.Result auto = Flow.of(ms, Set.of("wheat"));
        assertEquals(new java.util.HashSet<>(auto.edges()), new java.util.HashSet<>(h.edges()));
        assertEquals(auto.groups(), h.groups());
    }

    @Test
    void aSourceSharesByWhatEachLineWants() {
        // Two querns (100 flour) to two ovens wanting 60 each, but one quern linked to one oven only.
        Flow.Machine q = new Flow.Machine("quern", List.of(MILL), 0);
        Flow.Machine o = new Flow.Machine("oven", List.of(BAKE), 80);
        Flow.Machine big = new Flow.Machine("big_oven", List.of(r("c:big", "big_oven", "flour", 3, "bread", 1, "heat", 200)), 80);
        Flow.Result f = Flow.of(List.of(q, o, big), Set.of("wheat"), java.util.Map.of(), List.of(new Flow.Line("in:wheat", "quern|c:milling", "wheat"),
                new Flow.Line("quern|c:milling", "oven|c:baking", "flour"), new Flow.Line("quern|c:milling", "big_oven|c:big", "flour")));
        double toOven = f.edges().stream().filter(e -> e.to().equals("oven|c:baking")).findFirst().orElseThrow().rate();
        double toBig = f.edges().stream().filter(e -> e.to().equals("big_oven|c:big")).findFirst().orElseThrow().rate();
        assertEquals(25, toOven, 1e-9);
        assertEquals(25, toBig, 1e-9);
    }

    @Test
    void aLineThatNoLongerFitsIsLeftOut() {
        List<Flow.Machine> ms = List.of(new Flow.Machine("quern", List.of(MILL), 0));
        Flow.Result f = Flow.of(ms, Set.of("wheat"), java.util.Map.of(),
                List.of(new Flow.Line("in:wheat", "quern|c:milling", "wheat"), new Flow.Line("quern|c:milling", "oven|c:baking", "flour")));
        assertEquals(2, f.edges().size()); // the wheat in, the flour out
        assertTrue(f.edges().stream().anyMatch(e -> e.to().equals("out:flour")));
    }
}
