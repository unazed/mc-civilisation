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
        assertEquals(List.of(Techs.AGRICULTURE), Techs.available(Set.of("workbench")));
        assertEquals(List.of(Techs.GRANARY, Techs.LOGISTICS, Techs.BAKING), Techs.available(Set.of("workbench", "agriculture")));
        assertEquals(List.of(Techs.LOGISTICS, Techs.BAKING), Techs.available(Set.of("workbench", "agriculture", "granary")));
        assertTrue(Techs.available(Set.of("workbench", "agriculture", "granary", "logistics", "baking")).isEmpty());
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
    void unlockedBlocks() {
        assertEquals("agriculture", Techs.unlocking("concord:farm").orElseThrow().id());
        assertEquals("workbench", Techs.unlocking("concord:house").orElseThrow().id());
        assertEquals("granary", Techs.unlocking("concord:granary").orElseThrow().id());
    }
}
