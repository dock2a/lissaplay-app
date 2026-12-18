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
    static final String ACT_REMIND = "com.lissaplay.iptv.REMIND_ALARM";
    static final String PREF_REM = "dockrec_remind";
    static final String CH_REM = "dockremind";

    static synchronized JSONArray loadRem(Context c) {
        try { return new JSONArray(c.getSharedPreferences(PREF_REM, Context.MODE_PRIVATE).getString("list", "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }
    static synchronized void saveRem(Context c, JSONArray a) {
        c.getSharedPreferences(PREF_REM, Context.MODE_PRIVATE).edit().putString("list", a.toString()).apply();
    }
    static synchronized JSONArray pendingRem(Context c) {
        JSONArray out = new JSONArray();
        long now = System.currentTimeMillis();
        JSONArray l = loadRem(c);
        for (int i = 0; i < l.length(); i++) { try { JSONObject o = l.getJSONObject(i); if (o.optLong("at") > now - 60000) out.put(o); } catch (Exception e) { } }
        return out;
    }
    static synchronized void addRem(Context c, JSONObject o) {
        try {
            String id = o.getString("id");
            JSONArray old = loadRem(c), n = new JSONArray();
            for (int i = 0; i < old.length(); i++) if (!id.equals(old.getJSONObject(i).optString("id"))) n.put(old.getJSONObject(i));
            n.put(o);
            saveRem(c, n);
            setRemAlarm(c, o);
        } catch (Exception e) { }
    }
    static synchronized JSONObject takeRem(Context c, String id) {
        JSONObject found = null;
        try {
            JSONArray old = loadRem(c), n = new JSONArray();
            for (int i = 0; i < old.length(); i++) {
                JSONObject o = old.getJSONObject(i);
                if (id.equals(o.optString("id"))) found = o; else n.put(o);
            }
            saveRem(c, n);
        } catch (Exception e) { }
        return found;
    }
    static PendingIntent remPending(Context c, String id) {
        Intent it = new Intent(c, RecReceiver.class).setAction(ACT_REMIND).setData(Uri.parse("dockrem://" + id)).putExtra("id", id);
        return PendingIntent.getBroadcast(c, 0, it, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
    static void cancelRem(Context c, String id) {
        takeRem(c, id);
        try { ((AlarmManager) c.getSystemService(Context.ALARM_SERVICE)).cancel(remPending(c, id)); } catch (Exception e) { }
    }
    static void setRemAlarm(Context c, JSONObject o) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            PendingIntent pi = remPending(c, o.getString("id"));
            long at = o.optLong("at");
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            try {
                if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } catch (SecurityException se) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); }
        } catch (Exception e) { }
    }
    static void notifyRem(Context c, JSONObject o) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new android.app.NotificationChannel(CH_REM, "Avisos de programa", NotificationManager.IMPORTANCE_HIGH));
            }
            Intent open = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
            PendingIntent pi = open == null ? null : PendingIntent.getActivity(c, 1, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            NotificationCompat.Builder b = new NotificationCompat.Builder(c, CH_REM)
                    .setSmallIcon(android.R.drawable.ic_popup_reminder)
                    .setContentTitle(o.optString("title", "Vai comecar"))
                    .setContentText(o.optString("text", ""))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setAutoCancel(true);
            if (pi != null) b.setContentIntent(pi);
            nm.notify(8000 + (int) (Math.abs(o.optString("id").hashCode()) % 1000), b.build());
        } catch (Exception e) { }
    }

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
        if (ACT_REMIND.equals(a)) {
            String rid = i.getStringExtra("id");
            if (rid == null) return;
            JSONObject ro = takeRem(c, rid);
            if (ro != null) notifyRem(c, ro);
            return;
        }
        if (Intent.ACTION_BOOT_COMPLETED.equals(a)) {
            JSONArray rl = loadRem(c);
            long rnow = System.currentTimeMillis();
            for (int k = 0; k < rl.length(); k++) {
                try {
                    JSONObject o = rl.getJSONObject(k);
                    if (o.optLong("at") > rnow) setRemAlarm(c, o); else takeRem(c, o.optString("id"));
                } catch (Exception e) { }
            }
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
