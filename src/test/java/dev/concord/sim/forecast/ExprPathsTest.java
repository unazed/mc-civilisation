package dev.concord.sim.forecast;

import dev.concord.sim.econ.Json;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExprPathsTest {
    private static final Map<String, Double> AT = Map.of("farmers", 3.0, "mouths", 2.5);

    @Test
    void arithmeticByTheUsualRules() {
        assertEquals(7, Expr.eval("1 + 2 * 3", AT), 0);
        assertEquals(9, Expr.eval("(1 + 2) * 3", AT), 0);
        assertEquals(7, Expr.eval("2 * 3 + 1", AT), 0);
        assertEquals(1, Expr.eval("6 / 3 - 1", AT), 0);
        assertEquals(-1.5, Expr.eval("-farmers / 2", AT), 0);
        assertEquals(5, Expr.eval("round(farmers * (mouths - 1))", AT), 0); // 4.5 rounds up
        assertEquals(4, Expr.eval("floor(farmers * (mouths - 1))", AT), 0);
        assertEquals(3, Expr.eval("min(farmers, 4)", AT), 0);
        assertEquals(2.5e3, Expr.eval("2.5e3", AT), 0);
        assertThrows(IllegalArgumentException.class, () -> Expr.eval("farmers + idle", AT));
        assertThrows(IllegalArgumentException.class, () -> Expr.eval("(farmers", AT));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pathsReachIntoObjectsAndLists() {
        Object doc = Json.parse("{\"villagers\": [{\"count\": 1}, {\"count\": 2}], \"farms\": []}");
        Paths.set(doc, "villagers[1].count", 5L);
        Paths.set(doc, "stock.minecraft:carrot", 64L);
        Paths.set(doc, "overrides.rules.tending", 2.0);
        Map<String, Object> m = (Map<String, Object>) doc;
        assertEquals(5L, ((Map<String, Object>) ((List<Object>) m.get("villagers")).get(1)).get("count"));
        assertEquals(64L, ((Map<String, Object>) m.get("stock")).get("minecraft:carrot"));
        assertEquals(2.0, ((Map<String, Object>) ((Map<String, Object>) m.get("overrides")).get("rules")).get("tending"));
        assertThrows(IllegalArgumentException.class, () -> Paths.set(doc, "farms[0].width", 9L));
    }
}
