package cz.mkdaniel.enterprisemessenger.ui.transform;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Verifies a room's unread-message state.
 */
public class RoomTest {

    /**
     * The unread mark is the server's answer about its own read cursors, so it arrives through the
     * constructor and cannot be rewritten by the list. Opening a channel sends the read receipt and
     * the next listing reports it read; a mark the row could clear itself would go blank on tap and
     * then come back, which reads as a bug.
     */
    @Test
    public void unreadStateDefaultsToFalseAndFollowsTheConstructor() {
        assertFalse(new Room("42", "general").hasNewMessages());
        assertFalse(new Room("42", "general", false).hasNewMessages());
        assertTrue(new Room("42", "general", true).hasNewMessages());
    }
}
