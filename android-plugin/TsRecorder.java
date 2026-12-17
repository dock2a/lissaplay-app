package com.lissaplay.iptv;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Grava um fluxo MPEG-TS (HTTP) em segmentos .ts + playlist index.m3u8.
 * Classe Java pura (sem Android) para poder ser testada fora do celular.
 */
public class TsRecorder {
    public interface Listener { void onProgress(long bytes, double seconds); }

    private final File dir;
    private final String url;
    private final long endAt;
    private final long segMs;
    private final Listener lis;

    private volatile boolean stop = false;
    private volatile HttpURLConnection cur;

    private final List<String> names = new ArrayList<String>();
    private final List<Double> durs = new ArrayList<Double>();
    private final List<Boolean> discs = new ArrayList<Boolean>();

    private volatile long total = 0;
    private volatile double seconds = 0;
    private OutputStream out;
    private long segBytes;
    private long segStart;
    private int segIdx = 0;
    private String segName;
    private boolean segDisc = false;
    private boolean nextDisc = false;
    public volatile String error = null;

    public TsRecorder(File dir, String url, long endAt, long segMs, Listener lis) {
        this.dir = dir; this.url = url; this.endAt = endAt; this.segMs = segMs; this.lis = lis;
    }

    public void stop() {
        stop = true;
        HttpURLConnection c = cur;
        if (c != null) { try { c.disconnect(); } catch (Exception e) { } }
    }

    public long bytes() { return total; }
    public double durationSec() { return seconds; }
    public int segments() { return names.size(); }

    public void run() {
        dir.mkdirs();
        int fails = 0;
        long lastData = System.currentTimeMillis();
        while (!stop && System.currentTimeMillis() < endAt) {
            InputStream in = null;
            long before = total;
            try {
                in = open(url);
                pump(in);
            } catch (Exception e) {
                if (!stop) error = String.valueOf(e.getMessage());
            } finally {
                if (in != null) { try { in.close(); } catch (Exception e) { } }
                HttpURLConnection c = cur;
                if (c != null) { try { c.disconnect(); } catch (Exception e) { } }
                closeSegment();
            }
            if (total > before) { fails = 0; lastData = System.currentTimeMillis(); }
            if (stop || System.currentTimeMillis() >= endAt) break;
            fails++;
            if (System.currentTimeMillis() - lastData > 10 * 60 * 1000L) { error = "sem sinal por mais de 10 minutos"; break; }
            try { Thread.sleep(Math.min(1000L * fails, 8000L)); } catch (InterruptedException e) { break; }
            nextDisc = true;
        }
        closeSegment();
        writePlaylist(true);
    }

    private InputStream open(String first) throws IOException {
        String u = first;
        for (int i = 0; i < 6; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) DockTv");
            cur = c;
            if (stop) { c.disconnect(); throw new IOException("parado"); }
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("redirecionamento invalido");
                u = new URL(new URL(u), loc).toString();
                continue;
            }
            if (code >= 400) { c.disconnect(); throw new IOException("HTTP " + code); }
            return c.getInputStream();
        }
        throw new IOException("redirecionamentos demais");
    }

    private void pump(InputStream in) throws IOException {
        byte[] head = new byte[188 * 6];
        int hl = 0;
        while (hl < head.length) {
            int n = in.read(head, hl, head.length - hl);
            if (n < 0) throw new IOException("fluxo terminou");
            hl += n;
            if (stop) return;
        }
        int off = -1;
        for (int i = 0; i < 188; i++) {
            if (head[i] == 0x47 && head[i + 188] == 0x47 && head[i + 376] == 0x47 && head[i + 564] == 0x47) { off = i; break; }
        }
        if (off < 0) throw new IOException("o canal nao enviou video MPEG-TS");
        openSegment();
        write(head, off, hl - off);
        byte[] buf = new byte[188 * 256];
        int n;
        while (!stop && (n = in.read(buf)) >= 0) {
            if (n == 0) continue;
            write(buf, 0, n);
            if (System.currentTimeMillis() >= endAt) break;
        }
    }

    private void write(byte[] b, int off, int len) throws IOException {
        while (len > 0) {
            if (System.currentTimeMillis() - segStart >= segMs) {
                int rem = (int) (segBytes % 188);
                if (rem == 0) {
                    closeSegment();
                    if (dir.getUsableSpace() < 300L * 1024 * 1024) { error = "pouco espaco no aparelho"; stop = true; return; }
                    openSegment();
                } else {
                    int w = Math.min(188 - rem, len);
                    out.write(b, off, w);
                    segBytes += w; total += w; off += w; len -= w;
                    continue;
                }
            }
            out.write(b, off, len);
            segBytes += len; total += len; len = 0;
        }
    }

    private void openSegment() throws IOException {
        segName = String.format(Locale.US, "seg%05d.ts", segIdx++);
        out = new BufferedOutputStream(new FileOutputStream(new File(dir, segName)), 1 << 16);
        segBytes = 0;
        segStart = System.currentTimeMillis();
        segDisc = nextDisc;
        nextDisc = false;
    }

    private void closeSegment() {
        if (out == null) return;
        try { out.flush(); out.close(); } catch (Exception e) { }
        out = null;
        File f = new File(dir, segName);
        long keep = (segBytes / 188) * 188;
        if (keep <= 0) {
            f.delete();
            return;
        }
        if (keep != segBytes) {
            try { RandomAccessFile r = new RandomAccessFile(f, "rw"); r.setLength(keep); r.close(); } catch (Exception e) { }
        }
        double d = (System.currentTimeMillis() - segStart) / 1000.0;
        names.add(segName); durs.add(d); discs.add(segDisc);
        seconds += d;
        writePlaylist(false);
        if (lis != null) lis.onProgress(total, seconds);
    }

    private void writePlaylist(boolean ended) {
        try {
            double max = 1;
            for (double d : durs) if (d > max) max = d;
            StringBuilder sb = new StringBuilder();
            sb.append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:").append((int) Math.ceil(max)).append("\n#EXT-X-MEDIA-SEQUENCE:0\n");
            for (int i = 0; i < names.size(); i++) {
                if (discs.get(i)) sb.append("#EXT-X-DISCONTINUITY\n");
                sb.append(String.format(Locale.US, "#EXTINF:%.3f,\n", durs.get(i))).append(names.get(i)).append("\n");
            }
            if (ended) sb.append("#EXT-X-ENDLIST\n");
            File tmp = new File(dir, "index.tmp");
            FileOutputStream fo = new FileOutputStream(tmp);
            fo.write(sb.toString().getBytes("UTF-8"));
            fo.close();
            File fin = new File(dir, "index.m3u8");
            if (!tmp.renameTo(fin)) { fin.delete(); tmp.renameTo(fin); }
        } catch (Exception e) { }
    }
}
