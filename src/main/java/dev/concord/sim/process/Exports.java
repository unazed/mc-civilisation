package dev.concord.sim.process;

import java.util.ArrayList;
import java.util.List;

/**
 * Which of a workshop's goods leave it, and from where (the owner's rule, 2026-12-22): an export is a
 * line like any other, from a group or a container ({@link Box}). By itself whatever no machine inside
 * takes and no container's linked for is exported by its maker, and what's in a container unasked by the
 * container; what's linked to one stays in it. The chief can take such a line away or draw one; what's then left with nowhere to go builds up where it is, and the page says so.
 * Only what differs from that is kept: a line to "out:item" for one drawn, to "held:item" for one taken away.
 */
public final class Exports {
    private static final String OUT = "out:", HELD = "held:";

    private Exports() {
    }

    /** Whether a group or container sends an item away. byItself: whether it would with nothing said. */
    public static boolean from(List<Flow.Line> said, String from, String item, boolean byItself) {
        for (Flow.Line l : said) if (l.from().equals(from) && l.item().equals(item)) return l.to().startsWith(OUT);
        return byItself;
    }

    /** What's said once a line is drawn (on) or taken away. */
    public static List<Flow.Line> with(List<Flow.Line> said, String from, String item, boolean byItself, boolean on) {
        List<Flow.Line> out = new ArrayList<>(said);
        out.removeIf(l -> l.from().equals(from) && l.item().equals(item));
        if (on != byItself) out.add(new Flow.Line(from, (on ? OUT : HELD) + item, item));
        return out;
    }
}
