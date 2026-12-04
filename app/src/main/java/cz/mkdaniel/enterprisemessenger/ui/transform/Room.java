package cz.mkdaniel.enterprisemessenger.ui.transform;

/**
 * Model representing a chat room/channel within a server.
 * <p>
 * It carries display data only. There used to be an {@code encryptionKey} field holding
 * {@code "ems-channel-" + id}, which was never a secret (anyone who can list channels can recompute
 * it) yet still travelled through navigation arguments and log lines; the real keys live sealed in
 * {@code ChannelKeyRegistry} and are read by id when a channel is opened.
 */
public class Room {

    private final String id;
    private final String name;
    /**
     * Whether the server's own read cursors report a message of this channel that this device has
     * not read. Final because it is the server's answer rather than a guess made here: the channel
     * is marked read by opening it, which sends the receipt, and the next listing carries that back.
     */
    private final boolean hasNewMessages;

    public Room(String id, String name, boolean hasNewMessages) {
        this.id = id;
        this.name = name;
        this.hasNewMessages = hasNewMessages;
    }

    public Room(String id, String name) {
        this(id, name, false);
    }

    /**
     * Returns the identifier.
     *
     * @return the identifier value
     */
    public String getId() {
        return id;
    }

    /**
     * Returns the name.
     *
     * @return the name value
     */
    public String getName() {
        return name;
    }

    /**
     * Returns whether new messages.
     *
     * @return new messages.
     */
    public boolean hasNewMessages() {
        return hasNewMessages;
    }

}
