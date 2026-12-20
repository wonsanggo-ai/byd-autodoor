package com.wonsa.bydautodoor;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class UpdateManager {
    public static final String MANIFEST_URL = "https://github.com/wonsanggo-ai/byd-autodoor/releases/latest/download/update.json";
    private static final String CH_ID = "autodoor_update";
    private static final int NOTIF_ID = 1002;
    public static final long CHECK_INTERVAL_MS = 6 * 3600_000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean busy = false;

    public static final class Info {
        public int versionCode = 0;
        public String versionName = "";
        public String apkUrl = "";
        public String sha256 = "";
        public long size = 0;
        public String notes = "";
        public String publishedAt = "";
    }

    public interface CheckCb {
        void onResult(Info info, boolean hasUpdate, String error);
    }

    public interface DownloadCb {
        void onProgress(int percent);

        void onDone(boolean ok, String message);
    }

    private UpdateManager() {
    }

    public static int currentVersionCode(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return (int) pi.getLongVersionCode();
        } catch (Throwable t) {
            return 0;
        }
    }

    public static String currentVersionName(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName == null ? "?" : pi.versionName;
        } catch (Throwable t) {
            return "?";
        }
    }

    public static Info parse(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        try {
            JSONObject o = new JSONObject(json);
            Info i = new Info();
            i.versionCode = o.optInt("versionCode", 0);
            i.versionName = o.optString("versionName", "");
            i.apkUrl = o.optString("apkUrl", "");
            i.sha256 = o.optString("sha256", "");
            i.size = o.optLong("size", 0);
            i.notes = o.optString("notes", "");
            i.publishedAt = o.optString("publishedAt", "");
            if (i.versionCode <= 0 || i.apkUrl.isEmpty()) return null;
            return i;
        } catch (Throwable t) {
            return null;
        }
    }

    public static String toJson(Info i) {
        try {
            JSONObject o = new JSONObject();
            o.put("versionCode", i.versionCode);
            o.put("versionName", i.versionName);
            o.put("apkUrl", i.apkUrl);
            o.put("sha256", i.sha256);
            o.put("size", i.size);
            o.put("notes", i.notes);
            o.put("publishedAt", i.publishedAt);
            return o.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    public static void checkAsync(Context ctx, boolean force, CheckCb cb) {
        final Context app = ctx.getApplicationContext();
        final int cur = currentVersionCode(app);
        long last = Prefs.sp(app).getLong(Prefs.UPDATE_LAST_CHECK, 0);
        long now = System.currentTimeMillis();
        if (!force && last > 0 && now >= last && now - last < CHECK_INTERVAL_MS) {
            Info ci = parse(Prefs.str(app, Prefs.UPDATE_CACHE_JSON, ""));
            if (ci != null) {
                final Info fi = ci;
                MAIN.post(() -> cb.onResult(fi, fi.versionCode > cur, null));
                return;
            }
        }
        if (busy) {
            MAIN.post(() -> cb.onResult(null, false, "이미 확인 중입니다"));
            return;
        }
        busy = true;
        new Thread(() -> {
            Info info = null;
            String err = null;
            HttpURLConnection con = null;
            try {
                con = (HttpURLConnection) new URL(MANIFEST_URL).openConnection();
                con.setConnectTimeout(8000);
                con.setReadTimeout(8000);
                con.setInstanceFollowRedirects(true);
                con.setRequestProperty("Accept", "application/json");
                con.setRequestProperty("User-Agent", "BYD-AutoDoor-Update");
                int code = con.getResponseCode();
                if (code == 200) {
                    String body = readAll(con.getInputStream());
                    info = parse(body);
                    if (info != null) {
                        Prefs.put(app, Prefs.UPDATE_CACHE_JSON, body);
                    } else {
                        err = "업데이트 정보 형식 오류";
                    }
                } else if (code == 404) {
                    err = "배포된 업데이트가 없습니다";
                } else {
                    err = "서버 응답 " + code;
                }
            } catch (Throwable t) {
                err = "확인 실패: " + t.getMessage();
            } finally {
                if (con != null) con.disconnect();
            }
            Prefs.sp(app).edit().putLong(Prefs.UPDATE_LAST_CHECK, System.currentTimeMillis()).apply();
            final Info fi = info;
            final String fe = err;
            busy = false;
            MAIN.post(() -> cb.onResult(fi, fi != null && fi.versionCode > cur, fe));
        }, "update-check").start();
    }

    private static String readAll(InputStream in) throws IOException {
        try (InputStream is = in; ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    public static boolean canInstall(Context c) {
        try {
            return Build.VERSION.SDK_INT < 26 || c.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable t) {
            return false;
        }
    }

    public static File updateDir(Context c) {
        return new File(c.getApplicationContext().getCacheDir(), "updates");
    }

    public static File apkFile(Context c) {
        return new File(updateDir(c), "update.apk");
    }

    /** Starts download if install permission is granted; otherwise opens the permission screen and remembers the request. */
    public static void startUpdate(Activity act, Info info, DownloadCb cb) {
        if (!canInstall(act)) {
            Prefs.put(act, Prefs.UPDATE_PENDING_JSON, toJson(info));
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.getPackageName()));
                act.startActivity(i);
            } catch (Throwable t) {
                try {
                    act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES));
                } catch (Throwable ignored) {
                }
            }
            cb.onDone(false, "설정에서 '이 출처의 앱 설치'를 허용한 뒤 앱으로 돌아오면 자동으로 이어서 받습니다");
            return;
        }
        download(act, info, cb);
    }

    public static void download(Context ctx, Info info, DownloadCb cb) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            File dir = updateDir(app);
            if (!dir.exists()) dir.mkdirs();
            File tmp = new File(dir, "update.apk.tmp");
            File out = apkFile(app);
            HttpURLConnection con = null;
            try {
                con = (HttpURLConnection) new URL(info.apkUrl).openConnection();
                con.setConnectTimeout(15000);
                con.setReadTimeout(30000);
                con.setInstanceFollowRedirects(true);
                con.setRequestProperty("User-Agent", "BYD-AutoDoor-Update");
                int code = con.getResponseCode();
                if (code != 200) throw new IOException("HTTP " + code);
                long total = con.getContentLengthLong();
                if (total <= 0) total = info.size;
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                long done = 0;
                int lastPct = -1;
                try (InputStream in = con.getInputStream(); FileOutputStream fo = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fo.write(buf, 0, n);
                        md.update(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            int pct = (int) Math.min(100, done * 100 / total);
                            if (pct != lastPct && (pct % 2 == 0 || pct == 100)) {
                                lastPct = pct;
                                final int fp = pct;
                                MAIN.post(() -> cb.onProgress(fp));
                            }
                        }
                    }
                }
                if (info.size > 0 && done != info.size) {
                    throw new IOException("크기 불일치 (" + done + "/" + info.size + ")");
                }
                if (info.sha256 != null && !info.sha256.isEmpty()) {
                    String got = hex(md.digest());
                    if (!got.equalsIgnoreCase(info.sha256)) throw new IOException("SHA-256 불일치");
                }
                if (out.exists()) out.delete();
                if (!tmp.renameTo(out)) throw new IOException("파일 저장 실패");
                Prefs.put(app, Prefs.UPDATE_PENDING_JSON, "");
                MAIN.post(() -> cb.onProgress(100));
                MAIN.post(() -> cb.onDone(true, "다운로드 완료"));
                install(app, out, cb);
            } catch (Throwable t) {
                if (tmp.exists()) tmp.delete();
                MAIN.post(() -> cb.onDone(false, "다운로드 실패: " + t.getMessage()));
            } finally {
                if (con != null) con.disconnect();
            }
        }, "update-download").start();
    }

    public static void install(Context ctx, File apk, DownloadCb cb) {
        try {
            Uri uri = UpdateFileProvider.uriFor(ctx, apk);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable t) {
            if (cb != null) MAIN.post(() -> cb.onDone(false, "설치 화면을 열 수 없어요: " + t.getMessage()));
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    public static void notifyUpdate(Context ctx, Info info) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CH_ID, "새 버전 알림", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("BYD AutoDoor 새 버전이 배포되면 알려줍니다");
            nm.createNotificationChannel(ch);
            Intent open = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, 50, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            String notes = info.notes == null ? "" : info.notes;
            Notification n = new Notification.Builder(ctx, CH_ID)
                    .setSmallIcon(R.drawable.ic_stat_autodoor)
                    .setContentTitle("BYD AutoDoor 새 버전 v" + info.versionName)
                    .setContentText("앱을 열어 업데이트하세요")
                    .setStyle(new Notification.BigTextStyle().bigText("새 버전 v" + info.versionName + "이(가) 나왔어요. 앱을 열고 '지금 업데이트'를 누르세요." + (notes.isEmpty() ? "" : "\n" + notes)))
                    .setAutoCancel(true)
                    .setContentIntent(pi)
                    .build();
            nm.notify(NOTIF_ID, n);
        } catch (Throwable ignored) {
        }
    }
}
