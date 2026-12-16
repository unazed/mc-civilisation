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
        assertEquals(List.of(Techs.MILLWRIGHTING, Techs.FIRE, Techs.AGRICULTURE, Techs.PLUMBING, Techs.MINING, Techs.FORESTRY), Techs.available(Set.of("workbench")));
        assertEquals(List.of(Techs.MILLWRIGHTING, Techs.FIRE, Techs.GRANARY, Techs.LOGISTICS, Techs.IRRIGATION, Techs.PLUMBING, Techs.MINING, Techs.FORESTRY, Techs.HUSBANDRY),
                Techs.available(Set.of("workbench", "agriculture")));
        // Baking needs fire as well as farming; pumps need a shaft as well as pipes.
        assertEquals(List.of(Techs.WINDMILLS, Techs.GEARING, Techs.ROPE_DRIVES, Techs.FIRE, Techs.GRANARY, Techs.LOGISTICS, Techs.IRRIGATION, Techs.PLUMBING, Techs.MINING, Techs.FORESTRY, Techs.HUSBANDRY),
                Techs.available(Set.of("workbench", "agriculture", "millwrighting")));
        assertEquals(List.of(Techs.WINDMILLS, Techs.GEARING, Techs.ROPE_DRIVES, Techs.FORCED_DRAUGHT, Techs.GRANARY, Techs.LOGISTICS, Techs.IRRIGATION, Techs.BAKING,
                Techs.PUMPS, Techs.MINING, Techs.FORESTRY, Techs.HUSBANDRY), Techs.available(Set.of("workbench", "agriculture", "millwrighting", "fire", "plumbing")));
        Set<String> all = new java.util.HashSet<>();
        for (Techs.Tech t : Techs.ALL) all.add(t.id());
        assertTrue(Techs.available(all).isEmpty());
    }

    @Test
    void timekeepingComesAfterGearing() {
        assertTrue(!Techs.TIMEKEEPING.manual());
        assertTrue(!Techs.available(Set.of("workbench", "millwrighting")).contains(Techs.TIMEKEEPING));
        assertTrue(Techs.available(Set.of("workbench", "millwrighting", "gearing")).contains(Techs.TIMEKEEPING));
    }

    @Test
    void everyTechHasAnAgeAndEachAgeIsATab() {
        int n = 0;
        for (Techs.Age age : Techs.Age.values()) {
            List<Techs.Tech> tab = Techs.tab(age, Techs.ALL);
            for (Techs.Tech t : tab) if (Techs.age(t.id()) == age) n++;
        }
        assertEquals(Techs.ALL.size(), n);
        assertEquals(Techs.Age.STEAM, Techs.age("rope_drives"));
        assertEquals(Techs.Age.WATER_AND_WIND, Techs.age("timekeeping"));
    }

    @Test
    void aTabStartsFromTheEarlierTechsItsOwnNeed() {
        List<Techs.Tech> steam = Techs.tab(Techs.Age.STEAM, Techs.ALL);
        // Pumps, fire, gearing (Water & Wind, Hand & Hearth) and millwrighting stand at its left edge.
        Map<String, Techs.Spot> web = Techs.web(steam);
        for (String stub : List.of("pumps", "fire", "gearing", "millwrighting")) assertEquals(0, web.get(stub).col(), stub);
        assertEquals(1, web.get("steam").col());
        assertEquals(2, web.get("steam_engines").col());
        assertEquals(3, web.get("condensing").col());
        assertEquals(1, web.get("rope_drives").col());
        assertEquals(web.size(), Set.copyOf(web.values()).size());
        // Hand & Hearth needs nothing before it.
        for (Techs.Tech t : Techs.tab(Techs.Age.HAND_AND_HEARTH, Techs.ALL)) assertEquals(Techs.Age.HAND_AND_HEARTH, Techs.age(t.id()));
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
        assertEquals(0, web.get("workbench").col());
        assertEquals(1, web.get("millwrighting").col());
        assertEquals(2, web.get("windmills").col());
        assertEquals(2, web.get("gearing").col());
        assertEquals(3, web.get("joinery").col());
        assertEquals(3, web.get("timekeeping").col());
        // A tech needing two hangs from the first it lists, a column past the deeper of them.
        assertEquals(2, web.get("forced_draught").col());
        assertEquals(web.get("fire").row(), web.get("forced_draught").row());
        assertEquals(2, web.get("baking").col());
        assertEquals(3, web.get("well_sinking").col());
        // A parent sits level with the middle of what grows from it.
        assertEquals((web.get("joinery").row() + web.get("timekeeping").row()) / 2, web.get("gearing").row());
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
