package de.roman.obddashboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.EnumSet;
import java.util.Set;

import org.junit.Test;

/** Seitennavigation (aus DashboardActivity herausgelöst, vorher ohne Test). */
public class PageTest {
    private static final Set<Page> TABS = EnumSet.of(Page.LIVE, Page.GRAPH, Page.DTC, Page.INFO);

    @Test public void tabsHaveNoParentAndHighlightThemselves() {
        for (Page tab : TABS) {
            assertNull(tab.parent());
            assertEquals(tab, tab.tab());
        }
    }

    @Test public void everySubPageLeadsBackToItsTabWithoutLoop() {
        for (Page p : Page.values()) {
            if (TABS.contains(p)) continue;
            assertNotNull(p + " braucht ein Zurück-Ziel", p.parent());
            Page q = p;
            int steps = 0;
            while (q.parent() != null) {
                q = q.parent();
                assertTrue(p + ": Zurück-Kette zu lang", ++steps <= 3);
            }
            assertEquals(p + ": Zurück endet beim hervorgehobenen Reiter", p.tab(), q);
        }
    }

    @Test public void knownRoutes() {
        assertEquals(Page.VALUES, Page.TRIPS.parent());
        assertEquals(Page.LIVE, Page.TRIPS.tab());
        assertEquals(Page.DTC, Page.DTC_DETAILS.parent());
        assertEquals(Page.INFO, Page.PLAN.parent());
    }
}
