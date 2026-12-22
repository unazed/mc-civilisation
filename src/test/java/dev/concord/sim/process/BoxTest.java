package dev.concord.sim.process;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoxTest {
    private static final Recipe HEAT = new Recipe("heat", "forge", List.of(new Recipe.Stack("bloom", 1)), List.of(new Recipe.Stack("hot", 1)),
            new Recipe.Effort(Recipe.Kind.HEAT, 100));
    private static final Recipe HAMMER = new Recipe("hammer", "anvil", List.of(new Recipe.Stack("hot", 1)), List.of(new Recipe.Stack("iron", 1)),
            new Recipe.Effort(Recipe.Kind.WORKER, 100));
    private static final Flow.Result FLOW = Flow.of(List.of(new Flow.Machine("forge", List.of(HEAT), 100), new Flow.Machine("anvil", List.of(HAMMER), 0)), List.of("bloom"));
    private static final String FORGE = "forge|heat", ANVIL = "anvil|hammer";

    private static Predicate<String> is(String item) {
        return item::equals;
    }

    @Test
    void withNoLinesItTakesAnythingAndGivesItToAnyMachine() {
        Box b = Box.of("box:1", List.of(), FLOW);
        assertTrue(b.accepts(is("iron")) && b.gives(ANVIL, is("hot")) && b.gives(FORGE, is("bloom")));
        assertTrue(b.keeps(is("bloom"), true)); // a material stays
        assertFalse(b.keeps(is("iron"), false)); // what's made is carted on
    }

    @Test
    void aLinkedSideDoesOnlyWhatsLinked() {
        Box in = Box.of("box:1", List.of(new Flow.Line(FORGE, "box:1", "hot")), FLOW);
        assertTrue(in.accepts(is("hot")) && !in.accepts(is("iron")));
        assertTrue(in.gives(FORGE, is("bloom"))); // its other side is open still
        Box out = Box.of("box:1", List.of(new Flow.Line("box:1", ANVIL, "hot")), FLOW);
        assertTrue(out.accepts(is("iron")) && out.gives(ANVIL, is("hot")) && !out.gives(FORGE, is("bloom")));
        assertTrue(out.keeps(is("hot"), false)); // made here, but it's waiting for the anvil
        assertFalse(out.keeps(is("bloom"), true)); // no machine may have it from here
    }

    @Test
    void onlyItsOwnLinesThatStillFitCount() {
        Box b = Box.of("box:1", List.of(new Flow.Line(FORGE, "box:2", "hot"), new Flow.Line("forge|gone", "box:1", "hot"),
                new Flow.Line("in:bloom", "box:1", "bloom"), new Flow.Line("box:1", ANVIL, "bloom")), FLOW);
        assertEquals(List.of(new Flow.Line("in:bloom", "box:1", "bloom")), b.in());
        assertTrue(b.out().isEmpty());
    }
}
