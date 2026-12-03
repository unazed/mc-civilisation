package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WorksTest {
    @Test
    void oldProfessionExperienceMovesToWorks() {
        Map<String, Long> out = Works.migrate(Map.of("farmer", 100L, "scholar", 40L, "miner", 7L, "baker", 11L));
        assertEquals(100L, (long) out.get("farming"));
        assertEquals(40L, (long) out.get("studying"));
        assertEquals(7L, (long) out.get("mining"));
        assertEquals(5L, (long) out.get("milling")); // a baker's, half and half, nothing lost to rounding
        assertEquals(6L, (long) out.get("baking"));
    }

    @Test
    void worksAlreadyMovedStayPut() {
        Map<String, Long> out = Works.migrate(Map.of("farming", 3L, "milling", 4L, "crushing", 5L));
        assertEquals(Map.of("farming", 3L, "milling", 4L, "crushing", 5L), out);
    }

    @Test
    void everyProfessionHasAWork() {
        for (Professions.Profession p : Professions.ALL) assertEquals(p.work(), Works.of(p.work().id()));
        assertEquals(Works.CARRYING, Professions.WORKSHOP.work());
    }
}
