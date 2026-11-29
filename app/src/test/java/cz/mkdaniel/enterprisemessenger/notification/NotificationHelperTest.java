package cz.mkdaniel.enterprisemessenger.notification;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.service.notification.StatusBarNotification;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowPendingIntent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Exercises notification behavior against Robolectric's Android framework simulation.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class NotificationHelperTest {

    private Context context;
    private NotificationManager notificationManager;
    private ShadowApplication shadowApplication;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        notificationManager = context.getSystemService(NotificationManager.class);
        assertNotNull(notificationManager);
        shadowApplication = (ShadowApplication) Shadow.extract(RuntimeEnvironment.getApplication());
        shadowApplication.grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
    }

    @After
    public void tearDown() {
        for (StatusBarNotification notification : notificationManager.getActiveNotifications()) {
            notificationManager.cancel(notification.getId());
        }
    }

    @Test
    public void createsNotificationChannelWithExpectedMetadata() {
        NotificationHelper.createNotificationChannel(context);

        NotificationChannel channel =
                notificationManager.getNotificationChannel(NotificationHelper.CHANNEL_ID);

        assertNotNull(channel);
        assertEquals(NotificationHelper.CHANNEL_NAME, channel.getName());
        assertEquals(NotificationHelper.CHANNEL_DESC, channel.getDescription());
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.getImportance());
    }

    @Test
    public void postsPluralMessageNotificationWithContentDeepLinkAndAutoCancel() {
        String serverName = "unit-test-server";
        long channelId = 42L;
        int notificationId = Math.abs(serverName.hashCode());

        NotificationHelper.showMessageNotification(context, serverName, 3, channelId);

        StatusBarNotification posted = findNotification(notificationId);
        assertNotNull(posted);
        Notification notification = posted.getNotification();
        assertEquals(serverName, notification.extras.getCharSequence(Notification.EXTRA_TITLE));
        assertEquals("3 new messages", notification.extras.getCharSequence(Notification.EXTRA_TEXT));
        assertEquals("3 new messages on " + serverName,
                notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        assertNotNull(notification.contentIntent);
        Intent contentIntent = ((ShadowPendingIntent) Shadow.extract(notification.contentIntent))
                .getSavedIntent();
        assertEquals(channelId, contentIntent.getLongExtra(NotificationHelper.EXTRA_CHANNEL_ID, -1L));
        assertEquals(serverName, contentIntent.getStringExtra(NotificationHelper.EXTRA_CHANNEL_NAME));
        assertTrue((notification.flags & Notification.FLAG_AUTO_CANCEL) != 0);

        NotificationHelper.cancelNotificationForServer(context, serverName);
        assertNull(findNotification(notificationId));
    }

    @Test
    public void postsSingularMessageForZeroOrOneCount() {
        String oneMessageServer = "single-message-server";
        String zeroMessageServer = "zero-message-server";

        NotificationHelper.showMessageNotification(context, oneMessageServer, 1);
        NotificationHelper.showMessageNotification(context, zeroMessageServer, 0);

        StatusBarNotification oneMessage = findNotification(Math.abs(oneMessageServer.hashCode()));
        StatusBarNotification zeroMessage = findNotification(Math.abs(zeroMessageServer.hashCode()));
        assertNotNull(oneMessage);
        assertNotNull(zeroMessage);
        Intent contentIntent = ((ShadowPendingIntent) Shadow.extract(
                oneMessage.getNotification().contentIntent)).getSavedIntent();
        assertFalse(contentIntent.hasExtra(NotificationHelper.EXTRA_CHANNEL_ID));
        assertFalse(contentIntent.hasExtra(NotificationHelper.EXTRA_CHANNEL_NAME));
        assertEquals("1 new message",
                oneMessage.getNotification().extras.getCharSequence(Notification.EXTRA_TEXT));
        assertEquals("1 new message",
                zeroMessage.getNotification().extras.getCharSequence(Notification.EXTRA_TEXT));
    }

    @Test
    public void channelNotificationsIncrementUnreadCountAndCancelResetsIt() {
        long channelId = 987654321L;
        String unreadPreference = "unread_Channel #" + channelId;
        String notificationName = "Channel #" + channelId;
        int notificationId = Math.abs(notificationName.hashCode());

        NotificationHelper.showChannelMessageNotification(context, channelId, "general");
        NotificationHelper.showChannelMessageNotification(context, channelId, "general");

        assertEquals(2, context.getSharedPreferences(
                "EnterpriseMessenger_Unread", Context.MODE_PRIVATE)
                .getInt(unreadPreference, 0));
        StatusBarNotification posted = findNotification(notificationId);
        assertNotNull(posted);
        assertEquals("2 new messages",
                posted.getNotification().extras.getCharSequence(Notification.EXTRA_TEXT));

        NotificationHelper.cancelNotificationForChannel(context, channelId);

        assertFalse(context.getSharedPreferences(
                "EnterpriseMessenger_Unread", Context.MODE_PRIVATE)
                .contains(unreadPreference));
        assertNull(findNotification(notificationId));
    }

    @Test
    public void doesNotPostWhenNotificationPermissionIsDenied() {
        String serverName = "permission-denied-server";
        int notificationId = Math.abs(serverName.hashCode());
        shadowApplication.denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
        assertEquals(PackageManager.PERMISSION_DENIED,
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS));

        NotificationHelper.showMessageNotification(context, serverName, 1);

        assertNull(findNotification(notificationId));
        assertNotNull(notificationManager.getNotificationChannel(NotificationHelper.CHANNEL_ID));
    }

    @Test
    public void ignoresNullContextWhenPostingOrCancellingServerNotification() {
        NotificationHelper.showMessageNotification(null, "ignored", 1);
        NotificationHelper.cancelNotificationForServer(null, "ignored");
        NotificationHelper.cancelNotificationForServer(context, null);
        NotificationHelper.cancelNotificationForChannel(null, 42L);
    }

    private StatusBarNotification findNotification(int id) {
        for (StatusBarNotification notification : notificationManager.getActiveNotifications()) {
            if (notification.getId() == id) {
                return notification;
            }
        }
        return null;
    }
}
