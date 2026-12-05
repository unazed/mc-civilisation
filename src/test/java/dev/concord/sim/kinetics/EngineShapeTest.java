package dev.concord.sim.kinetics;

import dev.concord.sim.flows.Cells;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineShapeTest {
    private final Map<Long, EngineShape.Part> world = new HashMap<>();

    private static long c(int x, int y, int z) {
        return Cells.pack(x, y, z);
    }

    private EngineShape.Found find(long start) {
        return EngineShape.find(start, 0, q -> world.getOrDefault(q, EngineShape.Part.NONE));
    }

    @Test
    void threeBedsWithCylindersAFlywheelAndAGovernor() {
        for (int x = 0; x < 3; x++) {
            world.put(c(x, 0, 0), EngineShape.Part.BED);
            world.put(c(x, 1, 0), EngineShape.Part.SMALL);
        }
        world.put(c(3, 0, 0), EngineShape.Part.FLYWHEEL);
        world.put(c(1, 2, 0), EngineShape.Part.GOVERNOR);
        EngineShape.Found f = find(c(2, 0, 0)); // from any bed
        assertTrue(f.formed());
        assertTrue(f.problems().isEmpty(), f.problems().toString());
        assertEquals(List.of(c(0, 0, 0), c(1, 0, 0), c(2, 0, 0)), f.beds());
        assertEquals(c(0, 0, 0), f.lead());
        assertEquals(3, f.cylinders().size());
        assertEquals(c(3, 0, 0), f.flywheel());
        assertEquals(c(1, 2, 0), f.governor());
    }

    @Test
    void aHorizontalCylinderLiesBeyondItsGuide() {
        world.put(c(0, 0, 0), EngineShape.Part.BED);
        world.put(c(0, 0, -1), EngineShape.Part.GUIDE);
        world.put(c(0, 0, -2), EngineShape.Part.LARGE);
        EngineShape.Found f = find(c(0, 0, 0));
        assertTrue(f.formed(), f.problems().toString());
        assertEquals(new EngineShape.Cylinder(c(0, 0, -2), SteamEngine.Size.LARGE, true), f.cylinders().get(0));
        assertEquals(List.of(c(0, 0, -1)), f.guides());
        assertTrue(f.problems().contains("no_flywheel") && f.problems().contains("no_governor"));
    }

    @Test
    void aCylinderStraightBesideABedWithNoGuideDoesntCount() {
        world.put(c(0, 0, 0), EngineShape.Part.BED);
        world.put(c(0, 0, 1), EngineShape.Part.SMALL);
        EngineShape.Found f = find(c(0, 0, 0));
        assertFalse(f.formed());
        assertTrue(f.problems().contains("no_cylinder"));
    }

    @Test
    void aBedWithoutItsCylinderIsNoEngine() {
        world.put(c(0, 0, 0), EngineShape.Part.BED);
        world.put(c(0, 1, 0), EngineShape.Part.SMALL);
        world.put(c(1, 0, 0), EngineShape.Part.BED);
        assertFalse(find(c(0, 0, 0)).formed());
    }

    @Test
    void fiveInARowIsTooLong() {
        for (int x = 0; x < 5; x++) {
            world.put(c(x, 0, 0), EngineShape.Part.BED);
            world.put(c(x, 1, 0), EngineShape.Part.SMALL);
        }
        EngineShape.Found f = find(c(4, 0, 0));
        assertFalse(f.formed());
        assertEquals("too_long", f.problems().get(0));
        assertNull(f.governor());
    }
}
