package com.lissaplay.iptv;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

public class RecReceiver extends BroadcastReceiver {
    static final String ACT_ALARM = "com.lissaplay.iptv.REC_ALARM";
    static final String PREF = "dockrec_sched";

    static synchronized JSONArray load(Context c) {
        try {
            SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            return new JSONArray(sp.getString("list", "[]"));
        } catch (Exception e) { return new JSONArray(); }
    }

    static synchronized void save(Context c, JSONArray a) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString("list", a.toString()).apply();
    }

    static synchronized void add(Context c, JSONObject o) {
        try {
            String id = o.getString("id");
            JSONArray old = load(c), n = new JSONArray();
            for (int i = 0; i < old.length(); i++) if (!id.equals(old.getJSONObject(i).optString("id"))) n.put(old.getJSONObject(i));
            n.put(o);
            save(c, n);
            setAlarm(c, o);
        } catch (Exception e) { }
    }

    static synchronized JSONObject take(Context c, String id) {
        JSONObject found = null;
        try {
            JSONArray old = load(c), n = new JSONArray();
            for (int i = 0; i < old.length(); i++) {
                JSONObject o = old.getJSONObject(i);
                if (id.equals(o.optString("id"))) found = o; else n.put(o);
            }
            save(c, n);
        } catch (Exception e) { }
        return found;
    }

    static void cancel(Context c, String id) {
        take(c, id);
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            am.cancel(pending(c, id));
        } catch (Exception e) { }
    }

    static PendingIntent pending(Context c, String id) {
        Intent it = new Intent(c, RecReceiver.class).setAction(ACT_ALARM).setData(Uri.parse("dockrec://" + id)).putExtra("id", id);
        return PendingIntent.getBroadcast(c, 0, it, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void setAlarm(Context c, JSONObject o) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            PendingIntent pi = pending(c, o.getString("id"));
            long at = o.optLong("startAt");
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            try {
                if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } catch (SecurityException se) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (Exception e) { }
    }

    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a)) {
            JSONArray l = load(c);
            long now = System.currentTimeMillis();
            for (int k = 0; k < l.length(); k++) {
                try {
                    JSONObject o = l.getJSONObject(k);
                    if (o.optLong("endAt") > now) setAlarm(c, o); else take(c, o.optString("id"));
                } catch (Exception e) { }
            }
            return;
        }
        if (ACT_ALARM.equals(a)) {
            String id = i.getStringExtra("id");
            if (id == null) return;
            JSONObject o = take(c, id);
            if (o == null) return;
            if (System.currentTimeMillis() >= o.optLong("endAt")) return;
            try {
                Intent s = new Intent(c, RecService.class).setAction(RecService.ACT_START);
                s.putExtra("id", o.optString("id"));
                s.putExtra("name", o.optString("name"));
                s.putExtra("channel", o.optString("channel"));
                s.putExtra("url", o.optString("url"));
                s.putExtra("endAt", o.optLong("endAt"));
                ContextCompat.startForegroundService(c, s);
            } catch (Exception e) {
                try {
                    RecService.ensureChannel(c);
                    NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                    nm.notify(7302, new NotificationCompat.Builder(c, RecService.CH)
                            .setSmallIcon(android.R.drawable.stat_notify_error)
                            .setContentTitle("Gravacao agendada nao iniciou")
                            .setContentText("Abra o Dock's Tv e permita alarmes exatos e uso da bateria sem restricao.")
                            .setAutoCancel(true).build());
                } catch (Exception e2) { }
            }
        }
    }
}
