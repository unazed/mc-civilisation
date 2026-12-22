package dev.concord.sim.process;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExportsTest {
    @Test
    void whatsSaidGoesOverWhatItWouldDoByItself() {
        assertTrue(Exports.from(List.of(), "anvil", "iron", true));
        assertFalse(Exports.from(List.of(), "anvil", "iron", false));
        List<Flow.Line> cut = Exports.with(List.of(), "anvil", "iron", true, false);
        assertFalse(Exports.from(cut, "anvil", "iron", true));
        assertTrue(Exports.from(cut, "anvil", "slag", true)); // only that item
        assertTrue(Exports.with(cut, "anvil", "iron", true, true).isEmpty()); // back as it was: nothing's kept
        List<Flow.Line> drawn = Exports.with(List.of(), "anvil", "iron", false, true); // linked to a barrel, and exported besides
        assertTrue(Exports.from(drawn, "anvil", "iron", false));
    }
}
