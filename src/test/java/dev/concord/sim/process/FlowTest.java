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
    private static final Recipe BAKE = r("c:baking", "oven", "flour", 3, "bread", 1, "heat", 200); // 20 an hour, 60 flour

    @Test
    void aQuernFeedsAnOvenThatWantsMore() {
        Flow.Result f = Flow.of(List.of(new Flow.Machine("quern", List.of(MILL), 0), new Flow.Machine("oven", List.of(BAKE), 0)), Set.of("wheat"));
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
                new Flow.Machine("oven", List.of(BAKE), 0)), Set.of("wheat"));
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
                new Flow.Machine("oven", List.of(BAKE), 0)), Set.of(), java.util.Map.of("wheat", 30.0));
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
        Flow.Result f = Flow.of(List.of(new Flow.Machine("oven", List.of(BAKE), 0)), Set.of(), java.util.Map.of("flour", 200.0));
        Flow.Edge flour = f.edges().stream().filter(e -> e.item().equals("flour")).findFirst().orElseThrow();
        assertEquals(Flow.State.OVER, flour.state());
        assertEquals(60, flour.rate(), 1e-9); // one oven takes 60 an hour however much comes
    }

    @Test
    void anOvenBurnsFuelAsAnImport() {
        Flow.Result f = Flow.of(List.of(new Flow.Machine("oven", List.of(BAKE), 0, "coal", 1600)), Set.of("flour", "coal"));
        Flow.Edge coal = f.edges().stream().filter(e -> e.item().equals("coal")).findFirst().orElseThrow();
        assertEquals(20 * 200 / 1600.0, coal.rate(), 1e-9); // 20 loaves an hour, 200 burn each, 1600 a coal
        Flow.Result none = Flow.of(List.of(new Flow.Machine("oven", List.of(BAKE), 0, "coal", 1600)), Set.of("flour"));
        assertTrue(none.problems().contains("missing:coal"));
    }
}
