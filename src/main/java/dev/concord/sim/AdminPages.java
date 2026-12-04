package dev.concord.sim;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Which parts of the admin snapshot a page of the admin menu needs beyond what every page gets.
 * A page's path is "colony/overview", "colony/research", "colony/timetables", or a settlement's id
 * then "/" and its page ("people", "wages", ...). Every snapshot carries every settlement in brief
 * (enough for the sidebar, the Overview and the settlement's Summary, Jobs, Market and Policies);
 * the costly sections are built only for the one settlement whose page is open.
 */
public final class AdminPages {
    private AdminPages() {
    }

    public enum Section {
        /** Each villager's work in full: their farm, workshop or mine, their walks, what they're doing (People). */
        WORK,
        /** The wages by profession (Wages). */
        WAGES,
        /** Buildings, links, exports, nodes and shared rooms (Buildings, Logistics). */
        STRUCTURES
    }

    /** The settlement a page is about (null for the colony's pages) and the sections it needs of it. */
    public record View(UUID settlement, Set<Section> sections) {
        public static final View BRIEF = new View(null, Set.of());

        /** The sections to build for settlement id. */
        public Set<Section> of(UUID id) {
            return settlement != null && settlement.equals(id) ? sections : Set.of();
        }
    }

    /** What the page at path needs; anything unknown or malformed needs nothing beyond the brief. */
    public static View of(String path) {
        if (path == null) return View.BRIEF;
        int slash = path.indexOf('/');
        if (slash <= 0) return View.BRIEF;
        UUID id;
        try {
            id = UUID.fromString(path.substring(0, slash));
        } catch (IllegalArgumentException e) {
            return View.BRIEF; // "colony/..."
        }
        Set<Section> need = switch (path.substring(slash + 1)) {
            case "people" -> EnumSet.of(Section.WORK);
            case "wages" -> EnumSet.of(Section.WAGES);
            case "buildings", "logistics" -> EnumSet.of(Section.STRUCTURES);
            default -> EnumSet.noneOf(Section.class);
        };
        return need.isEmpty() ? View.BRIEF : new View(id, Set.copyOf(need));
    }

    /** Whether a snapshot built for the page builtFor has everything the page wanted shows. */
    public static boolean covers(String builtFor, String wanted) {
        View want = of(wanted);
        if (want.sections().isEmpty()) return true;
        View built = of(builtFor);
        return want.settlement().equals(built.settlement()) && built.sections().containsAll(want.sections());
    }
}
