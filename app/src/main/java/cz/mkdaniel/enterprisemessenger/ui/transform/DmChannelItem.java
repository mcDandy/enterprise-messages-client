package cz.mkdaniel.enterprisemessenger.ui.transform;

/**
 * Model representing an aggregated Direct Message (DM) channel across virtual servers.
 */
public class DmChannelItem {

    private final long serverId;
    private final String roomId;
    private final String roomName;
    private final long peerUserId;
    private final String peerName;
    private boolean hasNewMessages;

    public DmChannelItem(long serverId, String roomId, String roomName, long peerUserId, String peerName, boolean hasNewMessages) {
        this.serverId = serverId;
        this.roomId = roomId;
        this.roomName = roomName;
        this.peerUserId = peerUserId;
        this.peerName = peerName;
        this.hasNewMessages = hasNewMessages;
    }

    public DmChannelItem(long serverId, String roomId, String roomName, long peerUserId, String peerName) {
        this(serverId, roomId, roomName, peerUserId, peerName, false);
    }

    public long getServerId() {
        return serverId;
    }

    public String getRoomId() {
        return roomId;
    }

    public String getRoomName() {
        return roomName;
    }

    public long getPeerUserId() {
        return peerUserId;
    }

    public String getPeerName() {
        return peerName;
    }

    public boolean hasNewMessages() {
        return hasNewMessages;
    }

    public void setHasNewMessages(boolean hasNewMessages) {
        this.hasNewMessages = hasNewMessages;
    }
}
