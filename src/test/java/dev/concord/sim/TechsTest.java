package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TechsTest {
    @Test
    void onlyTheRootIsAvailableAtFirst() {
        assertEquals(List.of(Techs.WORKBENCH), Techs.available(Set.of()));
        assertEquals(List.of(Techs.MILLWRIGHTING, Techs.FIRE, Techs.AGRICULTURE, Techs.PLUMBING, Techs.MINING), Techs.available(Set.of("workbench")));
        assertEquals(List.of(Techs.MILLWRIGHTING, Techs.FIRE, Techs.GRANARY, Techs.LOGISTICS, Techs.IRRIGATION, Techs.PLUMBING, Techs.MINING),
                Techs.available(Set.of("workbench", "agriculture")));
        // Baking needs fire as well as farming; pumps need a shaft as well as pipes.
        assertEquals(List.of(Techs.WINDMILLS, Techs.GEARING, Techs.ROPE_DRIVES, Techs.FIRE, Techs.GRANARY, Techs.LOGISTICS, Techs.IRRIGATION, Techs.PLUMBING, Techs.MINING),
                Techs.available(Set.of("workbench", "agriculture", "millwrighting")));
        assertEquals(List.of(Techs.WINDMILLS, Techs.GEARING, Techs.ROPE_DRIVES, Techs.FORCED_DRAUGHT, Techs.GRANARY, Techs.LOGISTICS, Techs.IRRIGATION, Techs.BAKING,
                Techs.PUMPS, Techs.MINING), Techs.available(Set.of("workbench", "agriculture", "millwrighting", "fire", "plumbing")));
        Set<String> all = new java.util.HashSet<>();
        for (Techs.Tech t : Techs.ALL) all.add(t.id());
        assertTrue(Techs.available(all).isEmpty());
    }

    @Test
    void manualTechsAreNeverAvailable() {
        assertTrue(Techs.TIMEKEEPING.manual());
        assertTrue(!Techs.available(Set.of()).contains(Techs.TIMEKEEPING));
        assertTrue(!Techs.available(Set.of("workbench", "agriculture")).contains(Techs.TIMEKEEPING));
    }

    @Test
    void everyPrerequisiteExists() {
        for (Techs.Tech t : Techs.ALL) {
            for (String r : t.requires()) assertTrue(Techs.get(r).isPresent(), t.id() + " needs " + r);
        }
    }

    @Test
    void pointsSplitByShare() {
        Map<String, Double> m = Techs.split(90, List.of("a", "b", "c"), Map.of("a", 2, "b", 1, "c", 0));
        assertEquals(60, m.get("a"), 1e-9);
        assertEquals(30, m.get("b"), 1e-9);
        assertTrue(!m.containsKey("c"));
        // Unset shares count as 1.
        assertEquals(45, Techs.split(90, List.of("a", "b"), Map.of()).get("a"), 1e-9);
        assertTrue(Techs.split(90, List.of("a"), Map.of("a", 0)).isEmpty());
    }

    @Test
    void skillFromDaysWorked() {
        assertEquals(Techs.Skill.NOVICE, Techs.skill(0));
        assertEquals(Techs.Skill.NOVICE, Techs.skill(Techs.APPRENTICE_TICKS - 1));
        assertEquals(Techs.Skill.APPRENTICE, Techs.skill(Techs.APPRENTICE_TICKS));
    }

    @Test
    void theWebGrowsToTheRightOneBranchEndToARow() {
        Map<String, Techs.Spot> web = Techs.web(Techs.ALL);
        assertEquals(new Techs.Spot(0, 5), web.get("workbench"));
        assertEquals(new Techs.Spot(1, 1), web.get("millwrighting"));
        assertEquals(new Techs.Spot(2, 0), web.get("windmills"));
        assertEquals(new Techs.Spot(2, 1), web.get("gearing"));
        assertEquals(new Techs.Spot(2, 2), web.get("rope_drives"));
        assertEquals(new Techs.Spot(1, 3), web.get("fire"));
        // A tech needing two hangs from the first it lists, a column past the deeper of them.
        assertEquals(new Techs.Spot(2, 3), web.get("forced_draught"));
        assertEquals(new Techs.Spot(1, 5), web.get("agriculture"));
        assertEquals(new Techs.Spot(2, 4), web.get("granary"));
        assertEquals(new Techs.Spot(2, 7), web.get("baking"));
        assertEquals(new Techs.Spot(1, 8), web.get("plumbing"));
        assertEquals(new Techs.Spot(2, 8), web.get("pumps"));
        assertEquals(new Techs.Spot(3, 8), web.get("well_sinking"));
        assertEquals(new Techs.Spot(2, 10), web.get("stamping"));
        // A tech that needs nothing starts its own tree under the rest.
        assertEquals(new Techs.Spot(0, 11), web.get("timekeeping"));
        // No two techs share a spot.
        assertEquals(web.size(), Set.copyOf(web.values()).size());
    }

    @Test
    void aTechWhoseNeedsArentShownStartsATree() {
        Map<String, Techs.Spot> web = Techs.web(List.of(Techs.AGRICULTURE, Techs.BAKING));
        assertEquals(new Techs.Spot(0, 0), web.get("agriculture"));
        assertEquals(new Techs.Spot(1, 0), web.get("baking"));
    }

    @Test
    void unlockedBlocks() {
        assertEquals("mining", Techs.unlocking("concord:prospectors_pick").orElseThrow().id());
        assertEquals("agriculture", Techs.unlocking("concord:farm").orElseThrow().id());
        assertEquals("workbench", Techs.unlocking("concord:house").orElseThrow().id());
        assertEquals("granary", Techs.unlocking("concord:granary").orElseThrow().id());
    }
}
