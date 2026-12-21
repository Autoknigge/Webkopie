package de.autoknigge.webkopie;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import androidx.core.content.ContextCompat;

/** Vordergrunddienst: hält die Sicherung am Leben, auch wenn die App im Hintergrund ist. */
public class KeepAliveService extends Service {
    static final String CH_RUN = "run", CH_DONE = "done", ACT_CANCEL = "de.autoknigge.webkopie.CANCEL", ACT_TOGGLE = "de.autoknigge.webkopie.TOGGLE";
    static final int ID_RUN = 41, ID_DONE = 42;
    static volatile Crawler active;
    private static volatile boolean running;
    static volatile boolean paused;

    static void setPaused(Context c, boolean p) {
        paused = p;
        update(c, p ? "Pausiert" : "Läuft …");
    }

    static void start(Context c) {
        running = true;
        ContextCompat.startForegroundService(c, new Intent(c, KeepAliveService.class));
    }

    static void update(Context c, String text) {
        if (!running) return;
        ((NotificationManager) c.getSystemService(NOTIFICATION_SERVICE)).notify(ID_RUN, build(c, text));
    }

    static void stop(Context c) {
        running = false;
        active = null;
        c.stopService(new Intent(c, KeepAliveService.class));
    }

    /** Beendet den Dienst und meldet das Ergebnis. */
    static void done(Context c, String message) {
        stop(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        channels(nm);
        PendingIntent open = PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(c, CH_DONE)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Webkopie")
                .setContentText(message)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build();
        nm.notify(ID_DONE, n);
    }

    private static void channels(NotificationManager nm) {
        nm.createNotificationChannel(new NotificationChannel(CH_RUN, "Sicherung läuft", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(CH_DONE, "Sicherung fertig", NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static Notification build(Context c, String text) {
        channels((NotificationManager) c.getSystemService(NOTIFICATION_SERVICE));
        PendingIntent open = PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent cancel = PendingIntent.getService(c, 1,
                new Intent(c, KeepAliveService.class).setAction(ACT_CANCEL),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent toggle = PendingIntent.getService(c, 2,
                new Intent(c, KeepAliveService.class).setAction(ACT_TOGGLE),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(c, CH_RUN)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(paused ? "Webkopie pausiert" : "Webkopie sichert …")
                .addAction(android.R.drawable.ic_media_pause, paused ? "Weiter" : "Pause", toggle)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Abbrechen", cancel)
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACT_TOGGLE.equals(intent.getAction())) {
            Crawler c = active;
            if (c != null) {
                if (c.isPaused()) c.resume(); else c.pause();
                paused = c.isPaused();
            }
            startForeground(ID_RUN, build(this, paused ? "Pausiert" : "Läuft …"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            return START_NOT_STICKY;
        }
        if (intent != null && ACT_CANCEL.equals(intent.getAction())) {
            Crawler c = active;
            if (c != null) c.cancel();
            startForeground(ID_RUN, build(this, "Wird abgebrochen …"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            return START_NOT_STICKY;
        }
        paused = false;
        startForeground(ID_RUN, build(this, "Starte …"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
