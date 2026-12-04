package cz.mkdaniel.enterprisemessenger.ui.transform;

import cz.mkdaniel.enterprisemessenger.R;

import java.util.Locale;

/**
 * Model class representing a <b>virtual</b> server (the server's {@code MessageServer} entity) in
 * the server list. It carries no address: every virtual server lives on the one physical server
 * whose address comes from {@code @string/server_ip} / {@code @integer/server_port}.
 * <p>
 * Holds the numeric id the physical server assigned to it, the display name, the server type
 * ("ORGANIZATION" or "DIRECT"), whether the signed-in user is its ADMINISTRATOR - which is what
 * gates the rename/delete affordances - an avatar resource and the unread message count.
 */
public class ServerViewItem {

    /**
     * Avatar palette the virtual servers are stamped with in list order. The avatars are bundled
     * drawables, so a virtual server needs nothing but its position to look stable across reloads.
     */
    private static final int[] AVATAR_DRAWABLES = {
            R.drawable.avatar_1,
            R.drawable.avatar_2,
            R.drawable.avatar_3,
            R.drawable.avatar_4,
            R.drawable.avatar_5,
            R.drawable.avatar_6,
            R.drawable.avatar_7,
            R.drawable.avatar_8,
            R.drawable.avatar_9,
            R.drawable.avatar_10,
            R.drawable.avatar_11,
            R.drawable.avatar_12,
            R.drawable.avatar_13,
            R.drawable.avatar_14,
            R.drawable.avatar_15,
            R.drawable.avatar_16
    };
    private final long serverId;
    private final String text;
    private final String type;
    private final boolean isAdmin;
    private final int drawableId;
    /**
     * How many of this server's channels hold a message this device has not read, as the server's
     * own read cursors reported it. Final because the count is the server's answer and not the
     * device's guess: opening a server shows its conversations without reading any of them, so
     * zeroing it locally would only hide the badge until the next refresh put it back.
     */
    private final int unreadCount;
    public ServerViewItem(long serverId, String text, String type, boolean isAdmin, int drawableId, int unreadCount) {
        this.serverId = serverId;
        this.text = text;
        this.type = type;
        this.isAdmin = isAdmin;
        this.drawableId = drawableId;
        this.unreadCount = unreadCount;
    }

    public ServerViewItem(long serverId, String text, String type, boolean isAdmin, int drawableId) {
        this(serverId, text, type, isAdmin, drawableId, 0);
    }

    /**
     * Avatar for the server at {@code index}; the id is accepted as well, so a freshly created
     * server keeps the same avatar as the same entry fetched again later.
     *
     * @param index the zero-based element index
     * @return the avatar drawable for index result
     */
    public static int avatarDrawableForIndex(int index) {
        final int safeIndex = index < 0 ? -index : index;

        return AVATAR_DRAWABLES[safeIndex % AVATAR_DRAWABLES.length];
    }

    /**
     * Numeric id of the virtual server, as handed out by {@code GET /api/servers}.
     *
     * @return the server identifier value
     */
    public long getServerId() {
        return serverId;
    }

    /**
     * String form of {@link #getServerId()}, used as the {@code DiffUtil} item key.
     *
     * @return the identifier value
     */
    public String getId() {
        return String.format(Locale.US, "%d", serverId);
    }

    /**
     * Returns the text.
     *
     * @return the text value
     */
    public String getText() {
        return text;
    }

    /**
     * {@code "ORGANIZATION"} or {@code "DIRECT"} as the server reports it.
     *
     * @return the type value
     */
    public String getType() {
        return type;
    }

    /**
     * Whether the signed-in user is {@code ADMINISTRATOR} of this virtual server; mirrors the
     * server-side membership check, so the UI only offers mutations the server will accept.
     *
     * @return admin.
     */
    public boolean isAdmin() {
        return isAdmin;
    }

    /**
     * Returns the drawable identifier.
     *
     * @return the drawable identifier value
     */
    public int getDrawableId() {
        return drawableId;
    }

    /**
     * Returns the unread count.
     *
     * @return the unread count value
     */
    public int getUnreadCount() {
        return unreadCount;
    }

    /**
     * Returns whether unread.
     *
     * @return unread.
     */
    public boolean hasUnread() {
        return unreadCount > 0;
    }
}
