package dev.concord.sim;

import dev.concord.sim.AdminPages.Section;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminPagesTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Test
    void eachSettlementPageNeedsItsOwnSections() {
        assertEquals(new AdminPages.View(A, Set.of(Section.WORK)), AdminPages.of(A + "/people"));
        assertEquals(new AdminPages.View(A, Set.of(Section.WAGES)), AdminPages.of(A + "/wages"));
        assertEquals(new AdminPages.View(B, Set.of(Section.STRUCTURES)), AdminPages.of(B + "/buildings"));
        assertEquals(new AdminPages.View(B, Set.of(Section.STRUCTURES)), AdminPages.of(B + "/logistics"));
        // The brief covers these.
        for (String p : new String[]{"summary", "jobs", "market", "policies"}) assertEquals(AdminPages.View.BRIEF, AdminPages.of(A + "/" + p));
    }

    @Test
    void colonyPagesAndNonsenseNeedOnlyTheBrief() {
        for (String p : new String[]{"colony/overview", "colony/research", "colony/timetables", "", "/people", "people", "x/people", null}) {
            AdminPages.View v = AdminPages.of(p);
            assertNull(v.settlement());
            assertTrue(v.sections().isEmpty());
        }
    }

    @Test
    void sectionsAreBuiltOnlyForThePagesSettlement() {
        AdminPages.View v = AdminPages.of(A + "/people");
        assertEquals(Set.of(Section.WORK), v.of(A));
        assertTrue(v.of(B).isEmpty());
        assertTrue(AdminPages.View.BRIEF.of(A).isEmpty());
    }

    @Test
    void aSnapshotCoversAPageWhenItHasThatSettlementsSections() {
        assertTrue(AdminPages.covers(A + "/people", A + "/people"));
        assertTrue(AdminPages.covers("colony/overview", A + "/summary"));
        assertTrue(AdminPages.covers(A + "/people", "colony/overview"));
        assertTrue(AdminPages.covers("", A + "/jobs"));
        assertTrue(AdminPages.covers(A + "/buildings", A + "/logistics"));
        assertFalse(AdminPages.covers("colony/overview", A + "/people"));
        assertFalse(AdminPages.covers(A + "/people", A + "/wages"));
        assertFalse(AdminPages.covers(B + "/people", A + "/people"));
        assertFalse(AdminPages.covers(null, A + "/logistics"));
    }
}
