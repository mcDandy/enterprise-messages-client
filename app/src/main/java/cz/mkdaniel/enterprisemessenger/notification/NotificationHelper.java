package cz.mkdaniel.enterprisemessenger.notification;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import cz.mkdaniel.enterprisemessenger.MainActivity;
import cz.mkdaniel.enterprisemessenger.R;

/**
 * Helper class for managing and posting Android notifications.
 * Displays total unread message count and server name according to requirements.
 */
public class NotificationHelper {

    public static final String CHANNEL_ID = "channel_enterprise_messages";
    public static final String CHANNEL_NAME = "Enterprise Messages";
    public static final String CHANNEL_DESC = "Notifications for new messages";
    public static final int PERMISSION_REQUEST_CODE = 1001;
    private static final String PREF_UNREAD = "EnterpriseMessenger_Unread";

    /**
     * Extras the tap intent carries so MainActivity can open the channel the notification is about
     * instead of dropping the user on the server list.
     */
    public static final String EXTRA_CHANNEL_ID = "cz.mkdaniel.enterprisemessenger.CHANNEL_ID";
    public static final String EXTRA_CHANNEL_NAME = "cz.mkdaniel.enterprisemessenger.CHANNEL_NAME";
    /**
     * Channel id of a notification that is not tied to one (a server-wide summary). No deep link.
     */
    public static final long NO_CHANNEL = -1L;

    private static int notificationIdCounter = 1000;

    /**
     * Creates the notification channel required on Android 8.0 (API 26) and higher.
     *
     * @param context the Android context used to access application resources and services
     */
    public static void createNotificationChannel(Context context) {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
        );
        channel.setDescription(CHANNEL_DESC);

        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.createNotificationChannel(channel);
        }
    }

    /**
     * Checks if notification permission is granted,
     * and requests it from the activity if it has not been granted.
     *
     * @param activity the activity requesting the permission
     */
    public static void checkAndRequestPermission(Activity activity) {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                    activity,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    PERMISSION_REQUEST_CODE
            );
        }
    }

    /**
     * Displays a notification showing only the number of new messages and the server name.
     *
     * @param context      App context
     * @param serverName   Display name of the server (e.g. "Server #1")
     * @param messageCount Total number of unread/new messages on this server
     */
    public static void showMessageNotification(Context context, String serverName, int messageCount) {
        showMessageNotification(context, serverName, messageCount, NO_CHANNEL);
    }

    /**
     * As {@link #showMessageNotification(Context, String, int)}, with the channel the notification
     * belongs to so tapping it opens that chat rather than the server list.
     *
     * @param context the Android context used to access application resources and services
     * @param serverName Display name of the server (e.g. "Server #1")
     * @param messageCount Total number of unread/new messages on this server
     * @param channelId channel to deep-link to, or {@link #NO_CHANNEL} for no deep link
     */
    public static void showMessageNotification(Context context, String serverName, int messageCount,
                                               long channelId) {
        if (context == null) return;

        // Ensure channel exists
        createNotificationChannel(context);

        // Check permission
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        // Prepare content text: "1 new message" or "X new messages"
        String countText = (messageCount <= 1)
                ? "1 new message"
                : messageCount + " new messages";

        String titleText = serverName != null ? serverName : "Enterprise Messenger";
        String contentText = countText + " on " + titleText;

        Intent intent = new Intent(context, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

        // The channel rides in the intent so MainActivity can navigate straight to that chat.
        // requestCode is the channel id, not a constant: PendingIntent matches on request code plus
        // intent, so sharing one code would make every channel's notification carry the first
        // channel's target.
        if (channelId >= 0) {
            intent.putExtra(EXTRA_CHANNEL_ID, channelId);
            intent.putExtra(EXTRA_CHANNEL_NAME, serverName);
        }

        PendingIntent pendingIntent = PendingIntent.getActivity(
                context,
                channelId >= 0 ? (int) channelId : 0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(titleText)
                .setContentText(countText)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(contentText))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                // The lists repost this notification on every refresh while a channel stays
                // unread, and each repost replaces the same notification. Without this the phone
                // would buzz again every few seconds about a message the user has already seen.
                .setOnlyAlertOnce(true)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true);

        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            // Use serverName hashcode or counter so notifications group or update per server
            int notificationId = serverName != null ? Math.abs(serverName.hashCode()) : ++notificationIdCounter;
            manager.notify(notificationId, builder.build());
        }
    }

    /**
     * Shows (or updates) the "N new messages" notification of a channel, for a chat frame that
     * arrives over the WebSocket while that channel is not the one on screen.
     *
     * @param context the Android context used to access application resources and services
     * @param channelId the identifier of the channel
     * @param channelName the channel name to use
     */
    public static void showChannelMessageNotification(Context context, long channelId, String channelName) {
        // Keyed by channel id so cancelNotificationForChannel() finds it again
        String name = (channelId >= 0 || channelName == null) ? "Channel #" + channelId : channelName;
        int count;
        synchronized (NotificationHelper.class) {
            SharedPreferences prefs = context.getSharedPreferences(PREF_UNREAD, Context.MODE_PRIVATE);
            count = prefs.getInt(unreadKey(name), 0) + 1;
            prefs.edit().putInt(unreadKey(name), count).apply();
        }
        showMessageNotification(context, name, count, channelId);
    }

    /**
     * Cancels the notification of a channel and resets its unread counter (user opened the channel).
     *
     * @param context the Android context used to access application resources and services
     * @param channelId the identifier of the channel
     */
    public static void cancelNotificationForChannel(Context context, long channelId) {
        if (context == null) return;
        String name = "Channel #" + channelId;
        context.getSharedPreferences(PREF_UNREAD, Context.MODE_PRIVATE).edit().remove(unreadKey(name)).apply();
        cancelNotificationForServer(context, name);
    }

    /**
     * Builds the preference key used to store an unread count.
     *
     * @param name the name to use
     * @return the unread key result
     */
    private static String unreadKey(String name) {
        return "unread_" + name;
    }

    /**
     * Cancels notifications for a specific server when user reads the messages.
     *
     * @param context the Android context used to access application resources and services
     * @param serverName the server name to use
     */
    public static void cancelNotificationForServer(Context context, String serverName) {
        if (context == null || serverName == null) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.cancel(Math.abs(serverName.hashCode()));
        }
    }
}
