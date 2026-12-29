package com.example.taifile;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicLongArray;

public class DownloadService extends Service {
    static volatile boolean paused;
    static volatile String status = "";
    static volatile int percent;
    private static volatile boolean running;
    private static final int PARTS = 4;
    private volatile String error;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("dl", "Tải file", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, note("Đang chuẩn bị…"));
        if (!running && intent != null) {
            running = true;
            paused = false;
            error = null;
            percent = 0;
            status = "Đang kết nối…";
            String url = intent.getStringExtra("url");
            new Thread(() -> {
                try {
                    download(url);
                } catch (Exception e) {
                    status = "Lỗi: " + e.getMessage();
                }
                getSystemService(NotificationManager.class).notify(1, note(status));
                running = false;
                stopForeground(STOP_FOREGROUND_DETACH);
                stopSelf();
            }).start();
        }
        return START_NOT_STICKY;
    }

    private Notification note(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
            new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "dl")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Tải File").setContentText(text)
            .setContentIntent(open).setOnlyAlertOnce(true).build();
    }

    private HttpURLConnection connect(String url, String range) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("Accept-Encoding", "identity");
        if (range != null) c.setRequestProperty("Range", range);
        return c;
    }

    private void download(String url) throws Exception {
        HttpURLConnection probe = connect(url, "bytes=0-0");
        int code = probe.getResponseCode();
        if (code != 200 && code != 206) throw new IOException("máy chủ trả về " + code);
        String name = URLUtil.guessFileName(url,
            probe.getHeaderField("Content-Disposition"), probe.getContentType());
        String etag = String.valueOf(probe.getHeaderField("ETag"));
        boolean ranged = code == 206;
        long total = probe.getContentLengthLong();
        if (ranged) {
            String cr = probe.getHeaderField("Content-Range");
            try {
                total = Long.parseLong(cr.substring(cr.indexOf('/') + 1));
            } catch (Exception e) {
                ranged = false;
                total = -1;
            }
        }
        probe.disconnect();

        int n = ranged && total > 1_000_000 ? PARTS : 1;
        long size = total;
        File part = new File(getFilesDir(), "file.part");
        SharedPreferences prefs = getSharedPreferences("app", MODE_PRIVATE);
        String key = url + "|" + total + "|" + etag + "|" + n;
        boolean resume = ranged && part.exists() && key.equals(prefs.getString("key", ""));
        if (!resume) part.delete();

        AtomicLongArray pos = new AtomicLongArray(n);
        String[] saved = prefs.getString("pos", "").split(",");
        for (int i = 0; i < n; i++)
            pos.set(i, resume && saved.length == n ? Long.parseLong(saved[i]) : Math.max(0, size) / n * i);
        prefs.edit().putString("key", key).putString("pos", join(pos)).apply();

        Thread[] threads = new Thread[n];
        for (int i = 0; i < n; i++) {
            int id = i;
            long end = i == n - 1 ? size - 1 : size / n * (i + 1) - 1;
            boolean useRange = ranged;
            threads[i] = new Thread(() -> {
                try {
                    fetch(url, part, pos, id, end, useRange);
                } catch (Exception e) {
                    error = e.getMessage();
                }
            });
            threads[i].start();
        }

        long last = sum(pos, size, n), time = System.currentTimeMillis();
        boolean alive = true;
        while (alive) {
            Thread.sleep(700);
            alive = false;
            for (Thread t : threads) alive |= t.isAlive();
            long done = sum(pos, size, n), now = System.currentTimeMillis();
            long speed = (done - last) * 1000 / Math.max(1, now - time) / 1024;
            last = done;
            time = now;
            percent = size > 0 ? (int) (done * 100 / size) : 0;
            status = name + "\n" + done / 1048576 + " MB"
                + (size > 0 ? " / " + size / 1048576 + " MB" : "") + " · " + speed + " KB/s";
            prefs.edit().putString("pos", join(pos)).apply();
            getSystemService(NotificationManager.class).notify(1, note(status));
        }

        if (paused) { status = ranged ? "Đã tạm dừng" : "Đã dừng (link này không tải tiếp được)"; return; }
        if (error != null) throw new IOException(error);
        save(part, name, prefs);
        percent = 100;
        status = "Xong: " + name;
    }

    private void fetch(String url, File part, AtomicLongArray pos, int id, long end, boolean ranged)
            throws IOException {
        long at = pos.get(id);
        if (ranged && at > end) return;
        HttpURLConnection c = connect(url, ranged ? "bytes=" + at + "-" + end : null);
        if (c.getResponseCode() != (ranged ? 206 : 200))
            throw new IOException("máy chủ từ chối (" + c.getResponseCode() + ")");
        try (InputStream in = c.getInputStream();
             RandomAccessFile out = new RandomAccessFile(part, "rw")) {
            out.seek(ranged ? at : 0);
            if (!ranged) pos.set(id, 0);
            byte[] buf = new byte[65536];
            int r;
            while (!paused && error == null && (r = in.read(buf)) != -1) {
                out.write(buf, 0, r);
                pos.addAndGet(id, r);
            }
        }
        if (!paused && error == null && end >= 0 && pos.get(id) <= end)
            throw new IOException("mất kết nối, bấm Tải tiếp");
    }

    private void save(File part, String name, SharedPreferences prefs) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, name);
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
            name.substring(name.lastIndexOf('.') + 1).toLowerCase());
        if (mime != null) v.put(MediaStore.Downloads.MIME_TYPE, mime);
        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("không tạo được file");
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            Files.copy(part.toPath(), out);
        }
        part.delete();
        prefs.edit().remove("key")
            .putString("history", name + "\t" + uri + "\n" + prefs.getString("history", "")).apply();
    }

    private static long sum(AtomicLongArray pos, long size, int n) {
        long s = 0;
        for (int i = 0; i < n; i++) s += pos.get(i) - (size > 0 ? size / n * i : 0);
        return s;
    }

    private static String join(AtomicLongArray pos) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < pos.length(); i++) b.append(i > 0 ? "," : "").append(pos.get(i));
        return b.toString();
    }
}
