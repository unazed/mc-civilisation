package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JournalTest {
    private static Journal.Topic topic(String id) {
        return Journal.TOPICS.stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void everyEntryHasANameOfItsOwnAndATechThatExists() {
        Set<String> seen = new HashSet<>();
        for (Journal.Entry e : Journal.entries()) {
            assertTrue(seen.add(e.id()), e.id());
            assertTrue(e.tech().isEmpty() || Techs.get(e.tech()).isPresent(), e.id() + " opens with " + e.tech());
            for (Journal.Task t : e.tasks()) {
                if (t.kind() == Journal.Kind.RESEARCH) assertTrue(Techs.get(t.what()).isPresent(), t.what());
            }
        }
    }

    @Test
    void aTopicShowsOnceItsFirstTechIsResearchedAndTheRestOfItIsLocked() {
        Journal.Topic coke = topic("coke");
        assertFalse(Journal.shown(coke, Set.of()));
        Set<String> researched = Set.of("coke_ovens");
        assertTrue(Journal.shown(coke, researched));
        assertEquals(Journal.Mark.NEW, Journal.mark(coke.entries().get(0), researched, Set.of(), Set.of()));
        assertEquals(Journal.Mark.LOCKED, Journal.mark(coke.entries().get(1), researched, Set.of(), Set.of()));
        assertTrue(Journal.shown(topic("settling"), Set.of()), "the first topic is there from the start");
    }

    /** The owner's rule: an entry never holds a number of the game's, only the name of a figure worked out from its rule. */
    @Test
    void noEntryWritesOutANumberOfTheGames() throws Exception {
        String lang;
        try (var in = JournalTest.class.getResourceAsStream("/assets/concord/lang/en_us.json")) {
            lang = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        var line = java.util.regex.Pattern.compile("\"(concord\\.journal\\.entry\\.[a-z_.0-9]+)\": \"((?:[^\"\\\\]++|\\\\.)*+)\"").matcher(lang); // possessive: an entry as long as the tar still's overflowed the stack without
        int seen = 0;
        while (line.find()) {
            if (!line.group(1).contains(".why") && !line.group(1).contains(".todo.")) continue;
            seen++;
            assertEquals(null, JournalFigures.problem(line.group(2)), line.group(1));
        }
        assertTrue(seen > 20, "the entries' words were found (" + seen + ")");
        assertEquals("a {=50} mm pipe keeps 40%".replace("{=50}", "50"), JournalFigures.fill("a {=50} mm pipe keeps {kiln.yield.cool}"));
    }

    @Test
    void anEntryIsNewThenUnderwayThenDone() {
        Journal.Topic coke = topic("coke");
        Journal.Entry oven = coke.entries().get(0);
        Set<String> researched = Set.of("coke_ovens"), read = new HashSet<>(), done = new HashSet<>();
        assertEquals(Journal.Mark.NEW, Journal.mark(coke, researched, read, done));
        read.add(oven.id());
        assertEquals(Journal.Mark.UNDERWAY, Journal.mark(oven, researched, read, done));
        assertEquals(Journal.Mark.UNDERWAY, Journal.mark(coke, researched, read, done));
        for (int i = 0; i < oven.tasks().size(); i++) done.add(Journal.key(oven, i));
        assertEquals(Journal.Mark.DONE, Journal.mark(oven, researched, read, done));
        // The topic isn't done while the rest of it is locked.
        assertEquals(Journal.Mark.UNDERWAY, Journal.mark(coke, researched, read, done));
    }
}
