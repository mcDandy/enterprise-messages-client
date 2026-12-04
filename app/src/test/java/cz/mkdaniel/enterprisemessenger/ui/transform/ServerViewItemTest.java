package cz.mkdaniel.enterprisemessenger.ui.transform;

import org.junit.Test;

import cz.mkdaniel.enterprisemessenger.R;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Verifies stable avatar selection and unread badge behavior for virtual servers.
 */
public class ServerViewItemTest {

    @Test
    public void avatarSelectionWrapsForPositiveAndNegativeIndices() {
        assertEquals(R.drawable.avatar_1, ServerViewItem.avatarDrawableForIndex(0));
        assertEquals(R.drawable.avatar_2, ServerViewItem.avatarDrawableForIndex(1));
        assertEquals(R.drawable.avatar_2, ServerViewItem.avatarDrawableForIndex(-1));
        assertEquals(R.drawable.avatar_1, ServerViewItem.avatarDrawableForIndex(16));
    }

    /**
     * The count is the server's answer about read cursors, so it arrives through the constructor
     * and cannot be rewritten by the list. Opening a server shows its conversations without reading
     * any of them, and a badge the row could clear itself would go blank on every tap.
     */
    @Test
    public void unreadBadgeFollowsTheCountTheServerReported() {
        assertFalse(new ServerViewItem(7L, "Engineering", "ORGANIZATION",
                true, R.drawable.avatar_1).hasUnread());
        assertFalse(new ServerViewItem(7L, "Engineering", "ORGANIZATION",
                true, R.drawable.avatar_1, 0).hasUnread());
        assertTrue(new ServerViewItem(7L, "Engineering", "ORGANIZATION",
                true, R.drawable.avatar_1, 2).hasUnread());
    }
}
