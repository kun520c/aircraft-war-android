package edu.hitsz.aircraftwar.android.network;

import static org.junit.Assert.*;
import org.junit.Test;

public class PendingSoloTest {
    @Test public void firstConnectionBindsOnceAndRetriesPreserveOriginalMatch() {
        PendingSolo offline = new PendingSolo("local-42", "HARD", 70, 900, null);
        PendingSolo bound = offline.bind("guest-a");
        assertNull(offline.owner);
        assertEquals("local-42", bound.matchId);
        assertEquals("guest-a", bound.owner);
        assertSame(bound, bound.bind("guest-a"));
        assertThrows(IllegalStateException.class, () -> bound.bind("guest-b"));
    }
}
