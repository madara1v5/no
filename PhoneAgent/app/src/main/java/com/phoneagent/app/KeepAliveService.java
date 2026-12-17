package com.phoneagent.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/* loaded from: /tmp/claude-0/s/067287888229/scratchpad/apk/classes.dex */
public class KeepAliveService extends Service {
    private static final String CHANNEL = "alive";
    private static final int ID = 7;
    private static volatile boolean running;
    private static volatile boolean working;

    static boolean running() {
        return running;
    }

    static boolean ensure(Context context, String str) {
        if (running) {
            return true;
        }
        try {
            context.startService(new Intent(context, (Class<?>) KeepAliveService.class));
            return true;
        } catch (RuntimeException e) {
            Engine.note("keep-alive service not started (" + str + "): " + e);
            return false;
        }
    }

    static void stop(Context context) {
        running = false;
        try {
            context.stopService(new Intent(context, (Class<?>) KeepAliveService.class));
        } catch (RuntimeException e) {
            Engine.note("keep-alive stop: " + e);
        }
    }

    static void setWorking(Context context, boolean z) {
        working = z;
        if (running) {
            try {
                NotificationManager notificationManager = (NotificationManager) context.getSystemService("notification");
                if (notificationManager != null) {
                    notificationManager.notify(ID, build(context));
                }
            } catch (RuntimeException e) {
                Engine.note("keep-alive notification: " + e);
            }
        }
    }

    private static Notification build(Context context) {
        Notification.Builder category = new Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_mark).setContentTitle(context.getString(R.string.app_name)).setContentText(context.getString(working ? R.string.alive_working : R.string.alive_ready)).setContentIntent(PendingIntent.getActivity(context, 2, new Intent(context, (Class<?>) MainActivity.class).addFlags(805306368), 201326592)).setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true).setCategory("service");
        if (Build.VERSION.SDK_INT >= 31) {
            category.setForegroundServiceBehavior(1);
        }
        return category.build();
    }

    private void promote() {
        try {
            NotificationManager notificationManager = (NotificationManager) getSystemService("notification");
            if (notificationManager != null) {
                NotificationChannel notificationChannel = new NotificationChannel(CHANNEL, getString(R.string.channel_alive), 2);
                notificationChannel.setShowBadge(false);
                notificationManager.createNotificationChannel(notificationChannel);
            }
            startForeground(ID, build(this));
            running = true;
            Engine.note("keep-alive service is in the foreground");
        } catch (RuntimeException e) {
            Engine.note("keep-alive service could not go to the foreground: " + e);
            try {
                stopSelf();
            } catch (RuntimeException e2) {
                Engine.note("keep-alive stopSelf: " + e2);
            }
        }
    }

    @Override // android.app.Service
    public void onCreate() {
        super.onCreate();
        promote();
    }

    @Override // android.app.Service
    public int onStartCommand(Intent intent, int i, int i2) {
        if (!running) {
            promote();
            return 1;
        }
        return 1;
    }

    @Override // android.app.Service
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Override // android.app.Service
    public IBinder onBind(Intent intent) {
        return null;
    }
}
