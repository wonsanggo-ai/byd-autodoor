package com.wonsa.bydautodoor;

import android.content.Context;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public final class RelayPairing {
    private static final int[] PORTS = {8765, 8766, 8767};
    private static final String NSD_TYPE = "_linklock-pair._tcp.";
    private static final long RETRY_WINDOW_MS = 45000;
    private static final long RETRY_GAP_MS = 2500;

    private static volatile String lastDebug = "";

    private RelayPairing() {
    }

    public static String getLastDebug() {
        return lastDebug;
    }

    public static final class Result {
        public final boolean ok;
        public final String devId;
        public final String key;
        public final String message;
        public final boolean zp;
        public final boolean vinSaved;
        public final boolean retry;
        public final String debug;

        Result(boolean ok, String devId, String key, String message) {
            this(ok, devId, key, message, false, false, false, "");
        }

        Result(boolean ok, String devId, String key, String message, boolean zp, boolean vinSaved, boolean retry, String debug) {
            this.ok = ok;
            this.devId = devId == null ? "" : devId;
            this.key = key == null ? "" : key;
            this.message = message == null ? "" : message;
            this.zp = zp;
            this.vinSaved = vinSaved;
            this.retry = retry;
            this.debug = debug == null ? "" : debug;
        }

        boolean connectFailure() {
            return message.startsWith("연결 거부") || message.startsWith("시간 초과") || message.contains("ConnectException");
        }
    }

    public interface Callback {
        default void onProgress(String msg) {
        }

        void onResult(Result r);
    }

    /** Parses linklock://pair?d=...&k=... or linklock://pair?c=...&k=... (ZP) or plain d=&k=. */
    public static Result parsePairCode(String raw) {
        if (raw == null) return new Result(false, "", "", "코드가 비어 있어요");
        String s = raw.trim();
        try {
            String q = s;
            if (s.contains("?")) q = s.substring(s.indexOf('?') + 1);
            Uri uri = Uri.parse("x://pair?" + q);
            String d = uri.getQueryParameter("d");
            String c = uri.getQueryParameter("c");
            boolean zp = (d == null || d.isEmpty()) && c != null && !c.isEmpty();
            if (d == null || d.isEmpty()) d = c;
            String k = uri.getQueryParameter("k");
            if (k == null) k = uri.getQueryParameter("key");
            if (k == null || k.trim().isEmpty()) {
                return new Result(false, "", "", "페어링 코드에 키(k)가 없어요");
            }
            return new Result(true, d == null ? "" : d.trim(), k.trim(), "코드 확인됨", zp, false, false, "");
        } catch (Exception e) {
            return new Result(false, "", "", "코드 형식이 올바르지 않아요");
        }
    }

    private static String abbreviate(String s, int max) {
        if (s == null) return "";
        String one = s.replace('\n', ' ').replace('\r', ' ').trim();
        return one.length() <= max ? one : one.substring(0, max) + "…";
    }

    private static Result postLanPair(String host, int port, String vin) {
        HttpURLConnection c = null;
        String dbg = "";
        try {
            URL url = new URL("http://" + host + ":" + port + "/lan-pair");
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(3500);
            c.setReadTimeout(4500);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            JSONObject body = new JSONObject();
            body.put("uid", "");
            body.put("vin", vin == null ? "" : vin.trim().toUpperCase(Locale.ROOT));
            byte[] out = body.toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(out.length);
            try (OutputStream os = c.getOutputStream()) {
                os.write(out);
            }
            int code = c.getResponseCode();
            InputStream is = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
            String text = readAll(is);
            dbg = "POST " + host + ":" + port + "/lan-pair → HTTP " + code + " " + abbreviate(text, 200);
            lastDebug = dbg;
            if (text.isEmpty()) return new Result(false, "", "", "응답 없음 (HTTP " + code + ")", false, false, false, dbg);
            JSONObject o = new JSONObject(text);
            if (!o.optBoolean("ok", false)) {
                String err = o.optString("error", "unknown");
                String msg;
                boolean retry = false;
                switch (err) {
                    case "closed":
                        msg = "페어링 창이 닫혀 있어요. 헤드유닛에서 '폰과 동기화'를 누른 뒤 60초 안에 다시 시도하세요.";
                        break;
                    case "not-ready":
                        msg = "릴레이가 아직 준비되지 않았어요 (서버 등록 중). 차 헤드유닛이 인터넷(핫스팟/와이파이)에 연결돼 있는지 확인하세요.";
                        retry = true;
                        break;
                    case "vin":
                        msg = "VIN 형식이 올바르지 않아요. 17자리 VIN을 확인하세요.";
                        break;
                    default:
                        msg = "릴레이 응답 오류: " + err;
                }
                return new Result(false, "", "", msg, false, false, retry, dbg);
            }
            String car = o.optString("car", "");
            String dev = o.optString("devId", "");
            boolean zp = !car.isEmpty();
            if (dev.isEmpty()) dev = car;
            boolean vinSaved = o.optBoolean("vin_saved", false);
            String k = o.optString("k", "");
            if (k.isEmpty()) return new Result(false, "", "", "릴레이가 키를 보내지 않았어요", zp, vinSaved, false, dbg);
            return new Result(true, dev, k, "릴레이와 동기화 완료", zp, vinSaved, false, dbg);
        } catch (java.net.ConnectException e) {
            lastDebug = "POST " + host + ":" + port + "/lan-pair → 연결 거부됨";
            return new Result(false, "", "", "연결 거부됨", false, false, false, lastDebug);
        } catch (java.net.SocketTimeoutException e) {
            lastDebug = "POST " + host + ":" + port + "/lan-pair → 시간 초과";
            return new Result(false, "", "", "시간 초과", false, false, false, lastDebug);
        } catch (Exception e) {
            lastDebug = "POST " + host + ":" + port + "/lan-pair → " + e.getClass().getSimpleName() + ": " + e.getMessage();
            return new Result(false, "", "", e.getClass().getSimpleName() + ": " + e.getMessage(), false, false, false, lastDebug);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static Result pairManualBlocking(String host, int[] ports, String vin, Callback progress) {
        long deadline = System.currentTimeMillis() + RETRY_WINDOW_MS;
        Result last = new Result(false, "", "", "연결 실패");
        int attempt = 0;
        while (true) {
            attempt++;
            boolean sawRetry = false;
            boolean sawConn = false;
            for (int port : ports) {
                last = postLanPair(host, port, vin);
                if (last.ok) return last;
                if (last.retry) {
                    sawRetry = true;
                    break;
                }
                if (last.connectFailure()) {
                    sawConn = true;
                    continue;
                }
                return last;
            }
            boolean canRetry = sawRetry || sawConn;
            if (!canRetry || System.currentTimeMillis() >= deadline) {
                if (sawRetry || last.retry) {
                    last = new Result(false, "", "", "릴레이가 아직 서버 등록(ZP) 중이에요. 차 헤드유닛을 인터넷(핫스팟/와이파이)에 연결한 뒤 '폰과 동기화'를 다시 눌러 주세요.", false, false, false, last.debug);
                }
                return last;
            }
            if (progress != null) {
                if (sawRetry) progress.onProgress("릴레이 서버 등록 대기 중… (" + attempt + "회 재시도)");
                else progress.onProgress("릴레이 응답 대기 중… (" + attempt + "회 재시도)");
            }
            try {
                Thread.sleep(RETRY_GAP_MS);
            } catch (InterruptedException ie) {
                return last;
            }
        }
    }

    public static Result pairManual(String hostPort, String vin) {
        return pairManual(hostPort, vin, null);
    }

    public static Result pairManual(String hostPort, String vin, Callback progress) {
        if (!Protocol.isValidVin(vin)) {
            return new Result(false, "", "", "VIN 17자리를 정확히 입력하세요");
        }
        String hp = hostPort == null ? "" : hostPort.trim();
        if (hp.isEmpty()) return new Result(false, "", "", "릴레이 IP를 입력하세요");
        String host = hp;
        int[] ports = PORTS;
        int idx = hp.lastIndexOf(':');
        if (idx > 0 && idx < hp.length() - 1) {
            try {
                int p = Integer.parseInt(hp.substring(idx + 1));
                host = hp.substring(0, idx);
                ports = new int[]{p};
            } catch (NumberFormatException ignored) {
            }
        }
        return pairManualBlocking(host, ports, vin, progress);
    }

    /** Discovers "_linklock-pair._tcp." on the current Wi-Fi and posts /lan-pair to the found relay. */
    public static void pairViaMdns(Context ctx, String vin, Callback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        if (!Protocol.isValidVin(vin)) {
            main.post(() -> cb.onResult(new Result(false, "", "", "VIN 17자리를 정확히 입력하세요")));
            return;
        }
        NsdManager nsd;
        try {
            nsd = (NsdManager) ctx.getApplicationContext().getSystemService(Context.NSD_SERVICE);
        } catch (Exception e) {
            nsd = null;
        }
        if (nsd == null) {
            main.post(() -> cb.onResult(new Result(false, "", "", "이 폰은 mDNS 검색을 지원하지 않아요. IP를 직접 입력하세요")));
            return;
        }
        final NsdManager fNsd = nsd;
        final AtomicBoolean finished = new AtomicBoolean(false);
        final AtomicBoolean resolving = new AtomicBoolean(false);
        final NsdManager.DiscoveryListener[] discHolder = new NsdManager.DiscoveryListener[1];

        final Runnable timeout = new Runnable() {
            @Override
            public void run() {
                if (finished.compareAndSet(false, true)) {
                    try {
                        if (discHolder[0] != null) fNsd.stopServiceDiscovery(discHolder[0]);
                    } catch (Throwable ignored) {
                    }
                    cb.onResult(new Result(false, "", "", "릴레이를 찾지 못했어요. 헤드유닛에서 '폰과 동기화'를 눌렀는지, 폰이 차 Wi-Fi/핫스팟에 연결됐는지 확인하세요."));
                }
            }
        };
        main.postDelayed(timeout, 55000);

        NsdManager.ResolveListener resolveListener = new NsdManager.ResolveListener() {
            @Override
            public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {
                resolving.set(false);
            }

            @Override
            public void onServiceResolved(NsdServiceInfo info) {
                if (finished.get()) return;
                String host = null;
                try {
                    if (Build.VERSION.SDK_INT >= 34) {
                        java.util.List<InetAddress> addrs = info.getHostAddresses();
                        if (addrs != null && !addrs.isEmpty()) host = addrs.get(0).getHostAddress();
                    } else {
                        InetAddress a = info.getHost();
                        if (a != null) host = a.getHostAddress();
                    }
                } catch (Throwable t) {
                    try {
                        InetAddress a = info.getHost();
                        if (a != null) host = a.getHostAddress();
                    } catch (Throwable ignored) {
                    }
                }
                if (host == null || host.isEmpty()) {
                    resolving.set(false);
                    return;
                }
                final String fHost = host;
                final int fPort = info.getPort();
                if (!finished.compareAndSet(false, true)) return;
                main.removeCallbacks(timeout);
                try {
                    if (discHolder[0] != null) fNsd.stopServiceDiscovery(discHolder[0]);
                } catch (Throwable ignored) {
                }
                new Thread(() -> {
                    int[] ports = fPort > 0 ? new int[]{fPort, 8765, 8766, 8767} : PORTS;
                    int[] uniq = new int[ports.length];
                    int n = 0;
                    for (int p : ports) {
                        boolean dup = false;
                        for (int j = 0; j < n; j++) if (uniq[j] == p) dup = true;
                        if (!dup) uniq[n++] = p;
                    }
                    int[] use = new int[n];
                    System.arraycopy(uniq, 0, use, 0, n);
                    Result fr = pairManualBlocking(fHost, use, vin, new Callback() {
                        @Override
                        public void onProgress(String msg) {
                            main.post(() -> cb.onProgress(msg));
                        }

                        @Override
                        public void onResult(Result r) {
                        }
                    });
                    main.post(() -> cb.onResult(fr));
                }, "lan-pair").start();
            }
        };

        NsdManager.DiscoveryListener listener = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String regType) {
            }

            @Override
            public void onServiceFound(NsdServiceInfo serviceInfo) {
                if (finished.get() || resolving.getAndSet(true)) return;
                try {
                    String type = serviceInfo.getServiceType();
                    if (type != null && !type.toLowerCase(Locale.ROOT).contains("linklock-pair")) {
                        resolving.set(false);
                        return;
                    }
                    fNsd.resolveService(serviceInfo, resolveListener);
                } catch (Throwable t) {
                    resolving.set(false);
                }
            }

            @Override
            public void onServiceLost(NsdServiceInfo serviceInfo) {
            }

            @Override
            public void onDiscoveryStopped(String serviceType) {
            }

            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                if (finished.compareAndSet(false, true)) {
                    main.removeCallbacks(timeout);
                    cb.onResult(new Result(false, "", "", "mDNS 검색 시작 실패(" + errorCode + ") — IP 직접 입력을 시도하세요"));
                }
            }

            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) {
            }
        };
        discHolder[0] = listener;
        try {
            fNsd.discoverServices(NSD_TYPE, NsdManager.PROTOCOL_DNS_SD, listener);
        } catch (Throwable t) {
            main.removeCallbacks(timeout);
            cb.onResult(new Result(false, "", "", "mDNS 검색 오류: " + t.getMessage()));
        }
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        is.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
}
