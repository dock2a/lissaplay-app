package com.lissaplay.iptv;

import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.app.Activity;
import android.app.PictureInPictureParams;
import android.util.Rational;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.InputStream;
import android.provider.Settings;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;

@CapacitorPlugin(name = "DockRec")
public class DockRecPlugin extends Plugin {

    static volatile boolean pipAuto = false;
    static DockRecPlugin inst;

    @Override
    public void load() { inst = this; }

    static void firePip(boolean active) {
        try {
            if (inst != null) { JSObject o = new JSObject(); o.put("active", active); inst.notifyListeners("pip", o); }
        } catch (Exception e) { }
    }

    static boolean doPip(Activity a) {
        if (Build.VERSION.SDK_INT < 26 || a == null) return false;
        try {
            PictureInPictureParams p = new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9)).build();
            return a.enterPictureInPictureMode(p);
        } catch (Exception e) { return false; }
    }

    @PluginMethod
    public void enterPip(final PluginCall call) {
        final Activity a = getActivity();
        if (a == null) { call.reject("sem activity"); return; }
        a.runOnUiThread(new Runnable() { public void run() {
            if (doPip(a)) call.resolve(); else call.reject("pip indisponivel");
        } });
    }

    @PluginMethod
    public void setPipAuto(PluginCall call) {
        pipAuto = Boolean.TRUE.equals(call.getBoolean("on", false));
        call.resolve();
    }

    @PluginMethod
    public void remind(PluginCall call) {
        try {
            RecReceiver.addRem(getContext(), new JSONObject(call.getData().toString()));
            call.resolve();
        } catch (Exception e) { call.reject("Nao foi possivel criar o aviso: " + e.getMessage()); }
    }

    @PluginMethod
    public void cancelRemind(PluginCall call) {
        String id = call.getString("id");
        if (id != null) RecReceiver.cancelRem(getContext(), id);
        call.resolve();
    }

    @PluginMethod
    public void httpGet(final PluginCall call) {
        final String u = call.getString("url");
        if (u == null || !u.startsWith("https://")) { call.reject("url invalida"); return; }
        new Thread(new Runnable() { public void run() {
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection();
                h.setConnectTimeout(12000); h.setReadTimeout(15000);
                h.setRequestProperty("User-Agent", "Mozilla/5.0 DockTv");
                int code = h.getResponseCode();
                InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                if (in != null) {
                    byte[] buf = new byte[8192]; int n;
                    while ((n = in.read(buf)) > 0) { b.write(buf, 0, n); if (b.size() > 3000000) break; }
                    in.close();
                }
                JSObject r = new JSObject();
                r.put("status", code);
                r.put("body", b.toString("UTF-8"));
                call.resolve(r);
            } catch (Exception e) { call.reject("falha: " + e.getMessage()); }
        } }).start();
    }

    private void openSettings(String action) {
        try {
            Context c = getContext();
            Intent i = new Intent(action, Uri.parse("package:" + c.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Exception e) { }
    }

    @PluginMethod
    public void ensureReady(PluginCall call) {
        boolean wantSched = Boolean.TRUE.equals(call.getBoolean("schedule", false));
        Context c = getContext();
        boolean notif = true;
        if (Build.VERSION.SDK_INT >= 33) {
            notif = ContextCompat.checkSelfPermission(c, "android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
            if (!notif) {
                try { ActivityCompat.requestPermissions(getActivity(), new String[]{"android.permission.POST_NOTIFICATIONS"}, 9101); } catch (Exception e) { }
            }
        }
        boolean exact = true;
        if (Build.VERSION.SDK_INT >= 31) {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            exact = am.canScheduleExactAlarms();
        }
        boolean batt = true;
        if (Build.VERSION.SDK_INT >= 23) {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            batt = pm.isIgnoringBatteryOptimizations(c.getPackageName());
        }
        if (wantSched && notif) {
            if (!exact) openSettings("android.settings.REQUEST_SCHEDULE_EXACT_ALARM");
            else if (!batt) openSettings("android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS");
        }
        JSObject r = new JSObject();
        r.put("notif", notif);
        r.put("exact", exact);
        r.put("battery", batt);
        call.resolve(r);
    }

    @PluginMethod
    public void start(PluginCall call) {
        try {
            Context c = getContext();
            Intent i = new Intent(c, RecService.class).setAction(RecService.ACT_START);
            i.putExtra("id", call.getString("id"));
            i.putExtra("name", call.getString("name"));
            i.putExtra("channel", call.getString("channel"));
            i.putExtra("url", call.getString("url"));
            i.putExtra("endAt", call.getData().getLong("endAt"));
            ContextCompat.startForegroundService(c, i);
            call.resolve();
        } catch (Exception e) {
            call.reject("Nao foi possivel iniciar: " + e.getMessage());
        }
    }

    @PluginMethod
    public void stop(PluginCall call) {
        RecService s = RecService.instance;
        if (s != null) s.requestStop();
        call.resolve();
    }

    @PluginMethod
    public void schedule(PluginCall call) {
        try {
            JSONObject o = new JSONObject(call.getData().toString());
            RecReceiver.add(getContext(), o);
            call.resolve();
        } catch (Exception e) {
            call.reject("Nao foi possivel agendar: " + e.getMessage());
        }
    }

    @PluginMethod
    public void cancelSchedule(PluginCall call) {
        String id = call.getString("id");
        if (id != null) RecReceiver.cancel(getContext(), id);
        call.resolve();
    }

    @PluginMethod
    public void remove(PluginCall call) {
        String id = call.getString("id");
        RecService s = RecService.instance;
        if (id != null && !id.contains("/") && !id.contains("..") && !(s != null && id.equals(s.id))) {
            deleteRec(new File(RecService.baseDir(getContext()), id));
        }
        call.resolve();
    }

    private static void deleteRec(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File x : l) deleteRec(x);
        f.delete();
    }

    private static String readAll(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096]; int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toString("UTF-8");
    }

    @PluginMethod
    public void list(PluginCall call) {
        Context c = getContext();
        JSObject res = new JSObject();
        JSArray recs = new JSArray();
        RecService s = RecService.instance;
        String activeId = s == null ? null : s.id;
        File[] dirs = RecService.baseDir(c).listFiles();
        if (dirs != null) {
            for (File d : dirs) {
                try {
                    File mf = new File(d, "meta.json");
                    if (!d.isDirectory() || !mf.exists()) continue;
                    JSONObject m = new JSONObject(readAll(mf));
                    if ("rec".equals(m.optString("status"))) {
                        if (d.getName().equals(activeId)) continue;
                        // gravacao interrompida (ex.: aparelho reiniciou): fecha a playlist
                        File pl = new File(d, "index.m3u8");
                        if (!pl.exists()) { deleteRec(d); continue; }
                        if (!readAll(pl).contains("#EXT-X-ENDLIST")) {
                            FileOutputStream fo = new FileOutputStream(pl, true);
                            fo.write("#EXT-X-ENDLIST\n".getBytes("UTF-8"));
                            fo.close();
                        }
                        m.put("status", "ok");
                        FileOutputStream mo = new FileOutputStream(mf);
                        mo.write(m.toString().getBytes("UTF-8"));
                        mo.close();
                    }
                    m.put("dir", d.getAbsolutePath());
                    recs.put(new JSObject(m.toString()));
                } catch (Exception e) { }
            }
        }
        res.put("recordings", recs);
        try { res.put("schedules", new JSArray(RecReceiver.load(c).toString())); } catch (Exception e) { res.put("schedules", new JSArray()); }
        try { res.put("reminders", new JSArray(RecReceiver.pendingRem(c).toString())); } catch (Exception e) { res.put("reminders", new JSArray()); }
        if (s != null) {
            JSObject a = new JSObject();
            a.put("id", s.id); a.put("name", s.name); a.put("channel", s.channel);
            a.put("start", s.startedAt); a.put("bytes", s.bytes());
            res.put("active", a);
        }
        call.resolve(res);
    }
}
