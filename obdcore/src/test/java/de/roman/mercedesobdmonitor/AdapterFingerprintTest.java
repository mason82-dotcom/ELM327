package de.roman.mercedesobdmonitor;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Set;

import static org.junit.Assert.*;

@RunWith(JUnit4.class)
public final class AdapterFingerprintTest {

    @Test
    public void knownAdaptersHaveReliableAtsh() {
        for (AdapterFingerprint.AdapterInfo info : AdapterFingerprint.KNOWN_ADAPTERS.values()) {
            if (info.adapterClass() != AdapterFingerprint.AdapterClass.CLONE
                    && info.adapterClass() != AdapterFingerprint.AdapterClass.UNKNOWN) {
                assertTrue("Adapter " + info.displayName() + " muss ATSH zuverlässig unterstützen",
                        info.atshReliable());
            }
        }
    }

    @Test
    public void cloneAdapterMarkedUnreliable() {
        AdapterFingerprint.AdapterInfo clone = AdapterFingerprint.KNOWN_ADAPTERS.get("CLONE_BLUE");
        assertNotNull(clone);
        assertEquals(AdapterFingerprint.AdapterClass.CLONE, clone.adapterClass());
        assertFalse("China-Klon muss als ATSH-unzuverlässig markiert sein", clone.atshReliable());
    }

    @Test
    public void reliableAtshAdaptersSetComplete() {
        Set<String> reliable = AdapterFingerprint.reliableAtshAdapters();
        assertTrue(reliable.contains("OBDLINK"));
        assertTrue(reliable.contains("VGATE"));
        assertTrue(reliable.contains("ELM327_ORIG"));
        assertTrue(reliable.contains("VGATE_BLE"));
        assertFalse(reliable.contains("CLONE_BLUE"));
    }

    @Test
    public void identifierMatching() {
        // Test the internal matching logic indirectly
        AdapterFingerprint.AdapterInfo obdlink = AdapterFingerprint.KNOWN_ADAPTERS.get("OBDLINK");
        assertTrue(obdlink.knownIdentifiers().contains("OBDLink MX"));
        assertTrue(obdlink.knownIdentifiers().contains("ELM327 v1.5"));
    }
}
