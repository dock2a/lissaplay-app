package com.lissaplay.iptv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import androidx.core.app.NotificationCompat;

import org.json.JSONObject;

import java.io.File;

public class RecService extends Service {
    public static volatile RecService instance;
    public static final String ACT_START = "com.lissaplay.iptv.REC_START";
    public static final String ACT_STOP = "com.lissaplay.iptv.REC_STOP";
    static final String CH = "dockrec";
    static final int NID = 7301;

    private volatile TsRecorder rec;
    private Thread th;
    private PowerManager.WakeLock wl;
    public volatile String id = "", name = "", channel = "";
    public volatile long startedAt = 0;

    public static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm.getNotificationChannel(CH) == null) {
                NotificationChannel ch = new NotificationChannel(CH, "Gravacoes", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("Gravacao de canais ao vivo");
                nm.createNotificationChannel(ch);
            }
        }
    }

    public static File baseDir(Context c) {
        File b = c.getExternalFilesDir(null);
        if (b == null) b = c.getFilesDir();
        return new File(b, "rec");
    }

    @Override public IBinder onBind(Intent i) { return null; }

    private Notification notif(String text) {
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        PendingIntent po = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent stop = new Intent(this, RecService.class).setAction(ACT_STOP);
        PendingIntent ps = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new NotificationCompat.Builder(this, CH)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Dock's Tv gravando")
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(po)
                .addAction(0, "Parar", ps)
                .build();
    }

    private void startFg(Notification n) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NID, n);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        ensureChannel(this);
        startFg(notif("Preparando gravacao..."));
        if (i == null) { endService(); return START_NOT_STICKY; }
        if (ACT_STOP.equals(i.getAction())) {
            TsRecorder r = rec;
            if (r != null) r.stop(); else endService();
            return START_NOT_STICKY;
        }
        if (th != null && th.isAlive()) return START_NOT_STICKY;

        id = i.getStringExtra("id"); if (id == null) id = "r" + System.currentTimeMillis();
        name = i.getStringExtra("name"); if (name == null) name = "Gravacao";
        channel = i.getStringExtra("channel"); if (channel == null) channel = "";
        final String url = i.getStringExtra("url");
        final long endAt = i.getLongExtra("endAt", System.currentTimeMillis() + 3600000L);
        if (url == null || System.currentTimeMillis() >= endAt) { endService(); return START_NOT_STICKY; }

        instance = this;
        startedAt = System.currentTimeMillis();
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dockrec:wl");
            wl.acquire(Math.max(60000L, endAt - System.currentTimeMillis() + 120000L));
        } catch (Exception e) { }

        final File dir = new File(baseDir(this), id);
        rec = new TsRecorder(dir, url, endAt, 30000L, new TsRecorder.Listener() {
            @Override public void onProgress(long bytes, double seconds) {
                writeMeta(dir, "rec");
                try {
                    NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                    nm.notify(NID, notif(name + " - " + (bytes / 1048576) + " MB"));
                } catch (Exception e) { }
            }
        });
        th = new Thread(new Runnable() {
            @Override public void run() {
                writeMeta(dir, "rec");
                try { rec.run(); } catch (Throwable t) { }
                finishRec(dir);
            }
        });
        th.start();
        return START_NOT_STICKY;
    }

    public void requestStop() {
        TsRecorder r = rec;
        if (r != null) r.stop();
    }

    public long bytes() { TsRecorder r = rec; return r == null ? 0 : r.bytes(); }

    private void writeMeta(File dir, String status) {
        try {
            TsRecorder r = rec;
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("name", name); o.put("channel", channel);
            o.put("start", startedAt);
            o.put("dur", r == null ? 0 : (long) (r.durationSec() * 1000));
            o.put("size", r == null ? 0 : r.bytes());
            o.put("segs", r == null ? 0 : r.segments());
            o.put("status", status);
            dir.mkdirs();
            java.io.FileOutputStream fo = new java.io.FileOutputStream(new File(dir, "meta.json"));
            fo.write(o.toString().getBytes("UTF-8"));
            fo.close();
        } catch (Exception e) { }
    }

    private static void deleteRec(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File x : l) deleteRec(x);
        f.delete();
    }

    private void finishRec(File dir) {
        TsRecorder r = rec;
        boolean ok = r != null && r.bytes() > 0;
        if (ok) writeMeta(dir, "ok"); else deleteRec(dir);
        try {
            if (ok) {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
                PendingIntent po = PendingIntent.getActivity(this, 2, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                Notification n = new NotificationCompat.Builder(this, CH)
                        .setSmallIcon(android.R.drawable.ic_media_play)
                        .setContentTitle("Gravacao salva")
                        .setContentText(name)
                        .setAutoCancel(true)
                        .setContentIntent(po)
                        .build();
                nm.notify(NID + 1, n);
            }
        } catch (Exception e) { }
        endService();
    }

    private void endService() {
        instance = null;
        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Exception e) { }
        try { stopForeground(true); } catch (Exception e) { }
        stopSelf();
    }

    @Override public void onDestroy() {
        instance = null;
        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Exception e) { }
        super.onDestroy();
    }
}
