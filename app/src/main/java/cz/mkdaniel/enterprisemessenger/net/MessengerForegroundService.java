package cz.mkdaniel.enterprisemessenger.net;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import cz.mkdaniel.enterprisemessenger.MainActivity;
import cz.mkdaniel.enterprisemessenger.R;
import cz.mkdaniel.enterprisemessenger.notification.NotificationHelper;

/**
 * Foreground service that maintains the WebSocket connection alive in the background
 * and displays a persistent status notification for Enterprise Messenger.
 */
public class MessengerForegroundService extends Service {

    public static final int FOREGROUND_NOTIFICATION_ID = 9999;
    private static final String ACTION_START = "cz.mkdaniel.enterprisemessenger.action.START_FGS";
    private static final String ACTION_STOP = "cz.mkdaniel.enterprisemessenger.action.STOP_FGS";

    public static void start(Context context) {
        Intent intent = new Intent(context, MessengerForegroundService.class);
        intent.setAction(ACTION_START);
        context.startForegroundService(intent);
    }

    public static void stop(Context context) {
        Intent intent = new Intent(context, MessengerForegroundService.class);
        intent.setAction(ACTION_STOP);
        context.stopService(intent);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationHelper.createNotificationChannel(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }

        Intent notificationIntent = new Intent(this, MainActivity.class);
        notificationIntent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this,
                0,
                notificationIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Notification notification = new NotificationCompat.Builder(this, NotificationHelper.CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Enterprise Messenger")
                .setContentText("Connected and listening for messages")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setContentIntent(pendingIntent)
                .build();

        try {
            startForeground(
                    FOREGROUND_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
            );
        } catch (Exception e) {
            startForeground(FOREGROUND_NOTIFICATION_ID, notification);
        }

        // Ensure connection manager is active
        AccountStore accountStore = new AccountStore(this);
        if (accountStore.isLoggedIn()) {
            ServerConnectionManager.getInstance(this).connect();
        }

        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
