package com.wonsa.bydautodoor;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.SparseArray;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@android.annotation.SuppressLint("MissingPermission")
public class AutoDoorService extends Service {
    public static final String ACTION_START = "com.wonsa.bydautodoor.action.START";
    public static final String ACTION_STOP = "com.wonsa.bydautodoor.action.STOP";
    public static final String ACTION_APPLY = "com.wonsa.bydautodoor.action.APPLY";
    public static final String ACTION_CMD = "com.wonsa.bydautodoor.action.CMD";
    public static final String EXTRA_CMD = "cmd";

    private static final int NOTIF_ID = 1001;
    private static final String CH_ID = "autodoor_fg";
    private static final UUID CMD_SVC = UUID.fromString(Protocol.CMD_SERVICE_UUID);

    private static final String LOCATION_OFF = "폰의 위치(GPS) 설정이 꺼져 있어 비콘을 받을 수 없습니다";
    /** Android silently downgrades a scan that runs longer than 10 minutes, so restart a little earlier. */
    private static final long SCAN_REFRESH_MS = 8 * 60 * 1000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // ---- state shared with MainActivity (UI polls these) ----
    public static volatile boolean running = false;
    public static volatile boolean scanning = false;
    public static volatile String scanError = "";
    public static volatile String phase = "FAR";
    public static volatile int lastRssi = -127;
    public static volatile int smoothRssi = -127;
    public static volatile long lastBeaconAt = 0;
    public static volatile String beaconUuid = "";
    public static volatile int lastMinor = 0;
    public static volatile int lastMajor = 0;
    public static volatile String relayAddr = "";
    public static volatile long relayAddrAt = 0;
    public static volatile String lastCommandAction = "";
    public static volatile String lastCommandResult = "";
    public static volatile long lastCommandResultAt = 0;
    public static volatile String lastEvent = "";

    private static final ArrayDeque<String> LOG = new ArrayDeque<>();

    public static List<String> getLogs() {
        synchronized (LOG) {
            return new ArrayList<>(LOG);
        }
    }

    /** Live signal state of a registered auxiliary beacon. */
    public static final class AuxSignal {
        public volatile int rssi = -127;
        public volatile int smooth = -127;
        public volatile long lastSeen = 0;
        public volatile int hitCount = 0;
        public volatile long assistUntil = 0;
    }

    public static final java.util.concurrent.ConcurrentHashMap<String, AuxSignal> AUX_SIGNALS = new java.util.concurrent.ConcurrentHashMap<>();

    public static AuxSignal getAuxSignal(String key) {
        return key == null ? null : AUX_SIGNALS.get(key);
    }

    // ---- instance ----
    private SharedPreferences sp;
    private BluetoothAdapter adapter;
    private PowerManager powerManager;
    private ScanCallback scanCallback;
    private boolean monitorWanted = false;
    private boolean foregroundStarted = false;
    private int scanModeUsed = -1;
    private long lastScanAttempt = 0;
    private long lastScanRestart = 0;
    private String lastNotifText = "";

    private long nearSince = 0;
    private long lowSince = 0;
    private String pendingAction = null;
    private long pendingAt = 0;
    private long suppressUnlockUntil = 0;
    private boolean commandInFlight = false;
    private long lastCmdSentAt = 0;

    private List<AuxBeacon> auxBeacons = new ArrayList<>();
    private String auxRaw = "";
    private long auxLoadedAt = 0;
    private boolean auxAssistWas = false;
    private long lastHoldLogAt = 0;
    private boolean updateCheckBusy = false;
    private boolean bgLocationWarned = false;
    /** Last time the relay's connectable command advertisement (service 4d18c0de) was seen. */
    private long cmdAdAt = 0;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            try {
                tick();
            } catch (Throwable t) {
                addLog("tick 오류: " + t);
            }
            MAIN.postDelayed(this, 200);
        }
    };

    private final BroadcastReceiver btReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
            if (state == BluetoothAdapter.STATE_ON) {
                addLog("블루투스 켜짐 → 스캔 재시작");
                scanModeUsed = -1;
                restartScan(desiredScanMode());
            } else if (state == BluetoothAdapter.STATE_OFF) {
                addLog("블루투스 꺼짐");
                stopScan();
                scanError = "블루투스가 꺼져 있습니다";
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        sp = Prefs.sp(this);
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = bm != null ? bm.getAdapter() : BluetoothAdapter.getDefaultAdapter();
        powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        createChannel();
        scanCallback = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult result) {
                MAIN.post(() -> handleScanResult(result));
            }

            @Override
            public void onScanFailed(int errorCode) {
                MAIN.post(() -> {
                    scanning = false;
                    scanError = "BLE 스캔 실패 코드 " + errorCode;
                    addLog(scanError);
                });
            }
        };
        try {
            IntentFilter f = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
            registerReceiver(btReceiver, f);
        } catch (Throwable ignored) {
        }
        phase = "FAR";
        lastRssi = -127;
        smoothRssi = -127;
        lastBeaconAt = 0;
        beaconUuid = "";
        lastMinor = 0;
        lastMajor = 0;
        relayAddr = "";
        relayAddrAt = 0;
        scanError = "";
        lastCommandResult = "";
        lastCommandResultAt = 0;
        nearSince = 0;
        lowSince = 0;
        pendingAction = null;
        suppressUnlockUntil = 0;
        commandInFlight = false;
        auxRaw = Prefs.str(this, Prefs.AUX_BEACONS, "[]");
        auxBeacons = AuxBeacon.load(this);
        auxLoadedAt = SystemClock.uptimeMillis();
        AUX_SIGNALS.keySet().retainAll(auxKeys());
        running = true;
        MAIN.post(ticker);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null && intent.getAction() != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            monitorWanted = false;
            Prefs.putBool(this, Prefs.SERVICE_ON, false);
            stopScan();
            running = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        ensureForeground();
        running = true;
        if (ACTION_START.equals(action)) {
            Prefs.putBool(this, Prefs.SERVICE_ON, true);
            monitorWanted = true;
            reloadAux(true);
            restartScan(desiredScanMode());
            addLog("BLE 감시 시작");
        } else if (ACTION_APPLY.equals(action)) {
            monitorWanted = true;
            reloadAux(true);
            restartScan(desiredScanMode());
            updateNotification(true);
        } else if (ACTION_CMD.equals(action)) {
            monitorWanted = true;
            if (!scanning) restartScan(desiredScanMode());
            String cmd = intent.getStringExtra(EXTRA_CMD);
            if (cmd != null && !cmd.isEmpty()) {
                sendCommand(cmd.toUpperCase(Locale.ROOT), true);
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        monitorWanted = false;
        MAIN.removeCallbacksAndMessages(null);
        stopScan();
        try {
            unregisterReceiver(btReceiver);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ===================== Foreground notification =====================

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CH_ID, "자동문 감시", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("BYD AutoDoor 근접 감지 상태");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private void ensureForeground() {
        Notification n = buildNotification();
        Throwable err = null;
        if (Build.VERSION.SDK_INT >= 29) {
            // "location" keeps beacon results flowing while the screen is off. Android 14 refuses that type when the
            // service is started from the background without "allow all the time", so fall back to connectedDevice.
            int cd = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
            int[] types = Perms.fineLocation(this)
                    ? new int[]{cd | ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION, cd}
                    : new int[]{cd};
            for (int type : types) {
                try {
                    startForeground(NOTIF_ID, n, type);
                    err = null;
                    boolean loc = (type & ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) != 0;
                    if (!loc && !Perms.backgroundLocation(this) && !bgLocationWarned) {
                        bgLocationWarned = true;
                        addLog("백그라운드 위치 권한 없음 — 화면이 꺼지면 비콘 수신이 끊길 수 있어요 (위치 '항상 허용' 권장)");
                    }
                    break;
                } catch (Throwable t) {
                    err = t;
                }
            }
        } else {
            try {
                startForeground(NOTIF_ID, n);
            } catch (Throwable t) {
                err = t;
            }
        }
        if (err == null) {
            foregroundStarted = true;
            lastNotifText = statusText();
        } else {
            addLog("포그라운드 시작 실패: " + err.getMessage());
        }
    }

    private PendingIntent cmdPi(String cmd, int req) {
        Intent i = new Intent(this, AutoDoorService.class).setAction(ACTION_CMD).putExtra(EXTRA_CMD, cmd);
        return PendingIntent.getService(this, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CH_ID)
                .setSmallIcon(R.drawable.ic_stat_autodoor)
                .setContentTitle("BYD AutoDoor")
                .setContentText(statusText())
                .setStyle(new Notification.BigTextStyle().bigText(statusText() + (lastCommandResult.isEmpty() ? "" : "\n최근 명령: " + lastCommandResult)))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(content)
                .addAction(new Notification.Action.Builder(0, "문 열기", cmdPi("UNLOCK", 11)).build())
                .addAction(new Notification.Action.Builder(0, "문 잠금", cmdPi("LOCK", 12)).build());
        return b.build();
    }

    private String statusText() {
        String p = "NEAR".equals(phase) ? "가까움" : "멀리 있음";
        long wall = System.currentTimeMillis();
        long age = lastBeaconAt == 0 ? -1 : wall - lastBeaconAt;
        if (age >= 0 && age < 5000) {
            p += " · " + smoothRssi + "dBm · " + Protocol.describeLockState(lastMinor, true);
        } else if (beaconUuid.isEmpty()) {
            p += " · 릴레이 신호 대기";
        } else {
            p += " · 신호 없음";
        }
        if (scanError != null && !scanError.isEmpty()) p += " · " + scanError;
        return p;
    }

    private void updateNotification(boolean force) {
        if (!foregroundStarted) return;
        String text = statusText();
        if (!force && text.equals(lastNotifText)) return;
        lastNotifText = text;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification());
        } catch (Throwable ignored) {
        }
    }

    // ===================== auxiliary beacons =====================

    private java.util.Set<String> auxKeys() {
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (AuxBeacon b : auxBeacons) keys.add(b.key);
        return keys;
    }

    private AuxBeacon findAux(String key) {
        if (key == null) return null;
        for (AuxBeacon b : auxBeacons) {
            if (key.equals(b.key)) return b;
        }
        return null;
    }

    private void reloadAux(boolean force) {
        long up = SystemClock.uptimeMillis();
        if (!force && up - auxLoadedAt < 2000) return;
        auxLoadedAt = up;
        String raw = Prefs.str(this, Prefs.AUX_BEACONS, "[]");
        if (!force && raw.equals(auxRaw)) return;
        boolean hadData = !auxRaw.isEmpty();
        auxRaw = raw;
        auxBeacons = AuxBeacon.load(this);
        AUX_SIGNALS.keySet().retainAll(auxKeys());
        if (hadData) addLog("보조 비콘 설정 갱신 (" + auxBeacons.size() + "개)");
        if (monitorWanted && scanning) restartScan(desiredScanMode());
        else scanModeUsed = -1;
    }

    private void handleAuxSignal(String key, int rssi, long wall) {
        AuxSignal s = AUX_SIGNALS.get(key);
        if (s == null) {
            s = new AuxSignal();
            AUX_SIGNALS.put(key, s);
        }
        if (s.lastSeen == 0) s.smooth = rssi;
        else s.smooth = (int) Math.round(0.35 * rssi + 0.65 * s.smooth);
        s.rssi = rssi;
        s.lastSeen = wall;
        int nearThr = Prefs.integer(this, Prefs.AUX_NEAR_RSSI, -62);
        if (s.smooth >= nearThr) {
            if (s.hitCount < 100) s.hitCount++;
        } else {
            s.hitCount = 0;
        }
        if (s.hitCount >= 2) s.assistUntil = wall + 4000; // 2 consecutive strong samples -> assist for 4s
    }

    private boolean auxHoldActive(long wall) {
        int holdThr = Prefs.integer(this, Prefs.AUX_HOLD_RSSI, -70);
        for (AuxBeacon ab : auxBeacons) {
            AuxSignal s = AUX_SIGNALS.get(ab.key);
            if (s != null && wall - s.lastSeen <= 3000 && s.smooth >= holdThr) return true;
        }
        return false;
    }

    private boolean auxAssistActive(long wall) {
        if (!Prefs.bool(this, Prefs.AUX_APPROACH_ON, true)) return false;
        for (AuxBeacon ab : auxBeacons) {
            if (ab.factoryDefault) continue; // factory-default iBeacons are hold-only
            AuxSignal s = AUX_SIGNALS.get(ab.key);
            if (s != null && s.assistUntil >= wall) return true;
        }
        return false;
    }

    // ===================== BLE scan =====================

    private boolean hasScanPermission() {
        return Perms.scan(this);
    }

    private int desiredScanMode() {
        long wall = System.currentTimeMillis();
        boolean screenOn = powerManager != null && powerManager.isInteractive();
        boolean active = lastBeaconAt > 0 && wall - lastBeaconAt < 3000;
        if (screenOn || "NEAR".equals(phase) || active) return ScanSettings.SCAN_MODE_LOW_LATENCY;
        return ScanSettings.SCAN_MODE_BALANCED;
    }

    private void stopScan() {
        try {
            if (adapter != null && scanCallback != null) {
                BluetoothLeScanner sc = adapter.getBluetoothLeScanner();
                if (sc != null) sc.stopScan(scanCallback);
            }
        } catch (Throwable ignored) {
        }
        scanning = false;
    }

    private void restartScan(int mode) {
        stopScan();
        startScan(mode);
    }

    private void startScan(int mode) {
        lastScanAttempt = SystemClock.uptimeMillis();
        if (!monitorWanted) return;
        if (!hasScanPermission()) {
            scanError = Perms.bluetooth(this) ? "위치 권한이 필요합니다 (비콘 수신용)" : "블루투스 권한이 필요합니다";
            scanning = false;
            return;
        }
        if (adapter == null) {
            scanError = "블루투스를 지원하지 않습니다";
            scanning = false;
            return;
        }
        try {
            if (!adapter.isEnabled()) {
                scanError = "블루투스가 꺼져 있습니다";
                scanning = false;
                return;
            }
            BluetoothLeScanner sc = adapter.getBluetoothLeScanner();
            if (sc == null) {
                scanError = "블루투스 스캐너를 열 수 없습니다";
                scanning = false;
                return;
            }
            List<ScanFilter> filters = new ArrayList<>();
            filters.add(new ScanFilter.Builder()
                    .setManufacturerData(0x004C, new byte[]{0x02, 0x15}, new byte[]{(byte) 0xFF, (byte) 0xFF})
                    .build());
            filters.add(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(CMD_SVC)).build());
            for (AuxBeacon ab : auxBeacons) {
                if (!ab.isIBeacon && ab.mac != null && !ab.mac.isEmpty()) {
                    try {
                        filters.add(new ScanFilter.Builder().setDeviceAddress(ab.mac).build());
                    } catch (Throwable ignored) {
                    }
                }
            }
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(mode)
                    .setReportDelay(0)
                    .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                    .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
                    .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                    .build();
            sc.startScan(filters, settings, scanCallback);
            scanning = true;
            scanError = Perms.locationEnabled(this) ? "" : LOCATION_OFF;
            scanModeUsed = mode;
            lastScanRestart = SystemClock.uptimeMillis();
        } catch (SecurityException se) {
            scanError = "블루투스 권한이 없습니다";
            scanning = false;
        } catch (Throwable t) {
            scanError = "스캔 오류: " + t.getMessage();
            scanning = false;
        }
    }

    private void handleScanResult(ScanResult result) {
        try {
            if (result == null) return;
            ScanRecord rec = result.getScanRecord();
            if (rec == null) return;
            long wall = System.currentTimeMillis();
            List<ParcelUuid> uuids = rec.getServiceUuids();
            String addr = result.getDevice() != null ? result.getDevice().getAddress() : null;
            if (uuids != null && addr != null) {
                for (ParcelUuid pu : uuids) {
                    if (pu != null && CMD_SVC.equals(pu.getUuid())) {
                        if (!addr.equals(relayAddr)) {
                            relayAddr = addr;
                            addLog("릴레이 명령 채널 발견: " + addr);
                        }
                        relayAddrAt = wall;
                        cmdAdAt = wall;
                        break;
                    }
                }
            }
            int rssi = result.getRssi();
            SparseArray<byte[]> mfr = rec.getManufacturerSpecificData();
            byte[] data = mfr != null ? mfr.get(0x004C) : null;
            Protocol.RawIBeacon rawIb = Protocol.parseAnyIBeacon(data, rssi);
            if (rawIb != null) {
                String auxKey = AuxBeacon.ibeaconKey(rawIb.uuidString, rawIb.major, rawIb.minor);
                if (findAux(auxKey) == null && AuxBeacon.migrateLegacy(auxBeacons, rawIb)) {
                    AuxBeacon.save(this, auxBeacons);
                    auxRaw = Prefs.str(this, Prefs.AUX_BEACONS, "[]");
                    AUX_SIGNALS.keySet().retainAll(auxKeys());
                    addLog("보조 비콘 식별값 보정 (major/minor 재계산)");
                }
                if (findAux(auxKey) != null) handleAuxSignal(auxKey, rssi, wall);
            }
            if (addr != null) {
                String mk = AuxBeacon.macKey(addr);
                AuxBeacon mb = findAux(mk);
                if (mb != null && !mb.isIBeacon) handleAuxSignal(mk, rssi, wall);
            }
            if (data == null) return;
            Protocol.Beacon b = Protocol.parseIBeacon(data, Prefs.str(this, Prefs.VIN, ""), rssi);
            if (b != null) {
                // The beacon may be sent from a different (non-connectable) address than the command channel.
                // Only use the beacon's address for commands when no command advertisement was seen lately.
                if (addr != null && wall - cmdAdAt > 30000) {
                    relayAddr = addr;
                    relayAddrAt = wall;
                }
                handleBeacon(b, wall);
            }
        } catch (Throwable t) {
            addLog("스캔 처리 오류: " + t);
        }
    }

    private void handleBeacon(Protocol.Beacon b, long wall) {
        boolean first = !b.uuidString.equals(beaconUuid);
        if (first) {
            smoothRssi = b.rssi;
            addLog(beaconUuid.isEmpty() ? "릴레이 비콘 발견 (" + shortUuid(b.uuidString) + ")" : "비콘 UUID 변경 → " + shortUuid(b.uuidString));
        } else {
            smoothRssi = (int) Math.round(0.35 * b.rssi + 0.65 * smoothRssi);
        }
        int prevMinor = lastMinor;
        boolean had = lastBeaconAt > 0;
        lastRssi = b.rssi;
        lastBeaconAt = wall;
        beaconUuid = b.uuidString;
        lastMinor = b.minor;
        lastMajor = b.major;
        if (had && (prevMinor & 0x0C) != (b.minor & 0x0C)) {
            int st = b.minor & 0x0C;
            if (st == 0x0C) addLog("비콘: 차 문 잠김");
            else if (st == 0x08) addLog("비콘: 차 문 열림");
        }
    }

    private String shortUuid(String u) {
        if (u == null || u.isEmpty()) return "?";
        return u.length() > 8 ? u.substring(0, 8) : u;
    }

    private void setRelayAddr(String addr) {
        if (addr == null || addr.isEmpty()) return;
        if (!addr.equals(relayAddr)) {
            relayAddr = addr;
            addLog("릴레이 BLE 주소: " + addr);
        }
        relayAddrAt = System.currentTimeMillis();
    }

    // ===================== proximity state machine =====================

    private void tick() {
        if (!monitorWanted) return;
        long wall = System.currentTimeMillis();
        long up = SystemClock.uptimeMillis();
        reloadAux(false);
        maybeCheckUpdate(wall);

        int want = desiredScanMode();
        if (!scanning) {
            if (up - lastScanAttempt >= 2500) startScan(want);
        } else if (want != scanModeUsed && up - lastScanRestart >= 2500) {
            restartScan(want);
        } else if (up - lastScanRestart >= SCAN_REFRESH_MS) {
            restartScan(want);
        }
        if (scanning && (scanError.isEmpty() || LOCATION_OFF.equals(scanError))) {
            scanError = Perms.locationEnabled(this) ? "" : LOCATION_OFF;
        }

        int nearRssi = Prefs.integer(this, Prefs.NEAR_RSSI, -67);
        int farRssi = Prefs.integer(this, Prefs.FAR_RSSI, -85);
        int nearHold = Prefs.integer(this, Prefs.NEAR_HOLD_MS, 1500);
        long farTimeout = Prefs.integer(this, Prefs.FAR_TIMEOUT_S, 8) * 1000L;

        boolean auxAssist = auxAssistActive(wall);
        if (auxAssist != auxAssistWas) {
            auxAssistWas = auxAssist;
            int boost = Math.max(0, Prefs.integer(this, Prefs.AUX_BOOST_DB, 8));
            if (auxAssist) addLog("보조 비콘 근접 보조 켜짐 (열림 기준 " + nearRssi + " → " + (nearRssi - boost) + " dBm)");
            else addLog("보조 비콘 근접 보조 꺼짐");
        }
        int nearEff = nearRssi - (auxAssist ? Math.max(0, Prefs.integer(this, Prefs.AUX_BOOST_DB, 8)) : 0);

        boolean active = lastBeaconAt > 0 && wall - lastBeaconAt <= 3000;
        boolean nearLevel = active && smoothRssi >= nearEff;
        if (nearLevel) {
            if (nearSince == 0) nearSince = wall;
        } else {
            nearSince = 0;
        }
        boolean near = nearLevel && nearSince > 0 && (wall - nearSince) >= nearHold;

        if (active && smoothRssi < farRssi) {
            if (lowSince == 0) lowSince = wall;
        } else {
            lowSince = 0;
        }
        boolean far = !active || (lowSince > 0 && wall - lowSince >= farTimeout);

        if ("FAR".equals(phase)) {
            if (near) {
                phase = "NEAR";
                onEnterNear(wall);
            }
        } else {
            if (far && !nearLevel) {
                phase = "FAR";
                onEnterFar(wall);
            }
        }

        if ("UNLOCK".equals(pendingAction) && !"NEAR".equals(phase)) pendingAction = null;
        if ("LOCK".equals(pendingAction) && !"FAR".equals(phase)) pendingAction = null;

        if (pendingAction != null && wall >= pendingAt && !commandInFlight) {
            String act = pendingAction;
            pendingAction = null;
            if ("UNLOCK".equals(act)) fireAutoUnlock(wall);
            else if ("LOCK".equals(act)) fireAutoLock(wall);
        }

        updateNotification(false);
    }

    private void onEnterNear(long wall) {
        addLog("근접 감지 (" + smoothRssi + " dBm)");
        if (!Prefs.bool(this, Prefs.AUTO_UNLOCK, true)) return;
        if (wall < suppressUnlockUntil) {
            addLog("방금 잠근 뒤라 자동 해제 보류");
            return;
        }
        if (Prefs.bool(this, Prefs.ONLY_IF_LOCKED, true) && wall - lastBeaconAt < 10000 && (lastMinor & 0x0C) == 0x08) {
            addLog("이미 열려 있어 자동 해제 생략");
            return;
        }
        int delay = Prefs.integer(this, Prefs.UNLOCK_DELAY_MS, 400);
        pendingAction = "UNLOCK";
        pendingAt = wall + delay;
        addLog("자동 해제 예약 (+" + delay + "ms)");
    }

    private void onEnterFar(long wall) {
        addLog("이탈 감지 (비콘 끊김)");
        if (!Prefs.bool(this, Prefs.AUTO_LOCK, true)) return;
        int delay = Prefs.integer(this, Prefs.LOCK_DELAY_S, 3) * 1000;
        pendingAction = "LOCK";
        pendingAt = wall + delay;
        addLog("자동 잠금 예약 (+" + (delay / 1000) + "초)");
    }

    private boolean drivingRecent(long wall) {
        return wall - lastBeaconAt <= 6000 && (lastMinor & 0x02) != 0;
    }

    private boolean carBtConnected() {
        try {
            if (adapter == null) return false;
            int a2dp = adapter.getProfileConnectionState(BluetoothProfile.A2DP);
            int hs = adapter.getProfileConnectionState(BluetoothProfile.HEADSET);
            return a2dp == BluetoothProfile.STATE_CONNECTED || hs == BluetoothProfile.STATE_CONNECTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean cooldownBlocks(long wall) {
        int cooldown = Prefs.integer(this, Prefs.COOLDOWN_S, 10) * 1000;
        return lastCmdSentAt > 0 && wall - lastCmdSentAt < cooldown;
    }

    private void fireAutoUnlock(long wall) {
        if (!"NEAR".equals(phase)) return;
        if (!Prefs.bool(this, Prefs.AUTO_UNLOCK, true)) return;
        if (Prefs.bool(this, Prefs.SKIP_DRIVING, true) && drivingRecent(wall)) {
            addLog("운전 중이라 자동 해제 보류");
            return;
        }
        if (Prefs.bool(this, Prefs.ONLY_IF_LOCKED, true) && wall - lastBeaconAt < 10000 && (lastMinor & 0x0C) == 0x08) {
            addLog("이미 열려 있어 자동 해제 생략");
            return;
        }
        if (cooldownBlocks(wall)) {
            addLog("명령 최소 간격 대기 — 자동 해제 생략");
            return;
        }
        addLog("자동 해제 실행");
        sendCommand("UNLOCK", false);
    }

    private void fireAutoLock(long wall) {
        if (!"FAR".equals(phase)) return;
        if (!Prefs.bool(this, Prefs.AUTO_LOCK, true)) return;
        if (Prefs.bool(this, Prefs.SKIP_DRIVING, true) && drivingRecent(wall)) {
            addLog("운전 중이라 자동 잠금 보류");
            return;
        }
        if (Prefs.bool(this, Prefs.SKIP_LOCK_WHEN_BT, true) && carBtConnected()) {
            addLog("차량 블루투스 연결 중 — 자동 잠금 보류 (폰이 차 안에 있을 수 있음)");
            return;
        }
        if (Prefs.bool(this, Prefs.AUX_HOLD_ON, true) && auxHoldActive(wall)) {
            if (wall - lastHoldLogAt > 10000) {
                lastHoldLogAt = wall;
                addLog("보조 비콘 근접 → 자동 잠금 보류 (트렁크 작업 등)");
            }
            pendingAction = "LOCK";
            pendingAt = wall + 2000;
            return;
        }
        if (cooldownBlocks(wall)) {
            addLog("명령 최소 간격 대기 — 자동 잠금 생략");
            return;
        }
        addLog("자동 잠금 실행");
        sendCommand("LOCK", false);
    }

    // ===================== command sending =====================

    private void sendCommand(String action, boolean manual) {
        long now = System.currentTimeMillis();
        if (commandInFlight) {
            if (manual) {
                lastCommandResult = "이전 명령을 처리 중이에요";
                lastCommandResultAt = now;
                addLog(lastCommandResult);
                updateNotification(true);
            }
            return;
        }
        String key = Prefs.str(this, Prefs.PAIR_KEY, "");
        if (key.isEmpty()) {
            failCommand(manual, "릴레이가 등록되지 않았어요. 먼저 릴레이와 동기화하세요.", now);
            return;
        }
        String auth;
        if (!beaconUuid.isEmpty()) {
            auth = beaconUuid;
        } else {
            auth = Protocol.beaconUuidForVin(Prefs.str(this, Prefs.VIN, "")).toString();
        }
        String json;
        try {
            // "ronly":1 selects the relay's D5 (Sealion 7) typed door-lock path: setAllDoorsLock(1=lock, 2=unlock).
            json = Protocol.buildCommandJson(key, auth, action, "{\"ronly\":1}");
        } catch (Exception e) {
            failCommand(manual, "명령 서명 실패: " + e.getMessage(), now);
            return;
        }
        commandInFlight = true;
        lastCmdSentAt = now;
        lastCommandAction = action;
        String kr = "UNLOCK".equals(action) ? "해제" : "잠금";
        addLog((manual ? "수동 " : "자동 ") + kr + " 명령 전송…");
        updateNotification(true);
        // BLE addresses rotate; a stale one only wastes the connect timeout, so let the client re-scan instead.
        String addr = relayAddr != null && now - relayAddrAt < 60000 ? relayAddr : "";
        RelayBleClient.send(this, addr, json, (ok, msg) -> {
            commandInFlight = false;
            String act = lastCommandAction;
            String clean = msg == null ? "" : msg.trim();
            String actKr = "UNLOCK".equals(act) ? "해제" : "잠금";
            long t = System.currentTimeMillis();
            if (ok) {
                lastCommandResult = actKr + " 완료" + (clean.isEmpty() || clean.equalsIgnoreCase("ok") ? "" : " (" + clean + ")");
                if ("LOCK".equals(act)) suppressUnlockUntil = t + 15000;
                addLog((manual ? "수동 " : "자동 ") + lastCommandResult);
            } else {
                lastCommandResult = actKr + " 실패: " + (clean.isEmpty() ? "알 수 없는 오류" : clean);
                addLog(lastCommandResult);
                String low = clean.toLowerCase(Locale.ROOT);
                if (low.contains("서명 검증 실패") || low.contains("unauthorized")) {
                    addLog("힌트: 릴레이 키/비콘 UUID가 바뀌었을 수 있어요 — 헤드유닛 '폰과 동기화' 후 다시 등록하세요");
                }
            }
            lastCommandResultAt = t;
            updateNotification(true);
        });
    }

    private void failCommand(boolean manual, String msg, long now) {
        lastCommandResult = msg;
        lastCommandResultAt = now;
        addLog(msg);
        updateNotification(true);
    }

    // ===================== auto update check =====================

    private void maybeCheckUpdate(long wall) {
        if (updateCheckBusy) return;
        long last = Prefs.sp(this).getLong(Prefs.UPDATE_LAST_CHECK, 0);
        if (last > 0 && wall >= last && wall - last < UpdateManager.CHECK_INTERVAL_MS) return;
        updateCheckBusy = true;
        Prefs.sp(this).edit().putLong(Prefs.UPDATE_LAST_CHECK, wall).apply();
        UpdateManager.checkAsync(this, true, (info, hasUpdate, error) -> {
            updateCheckBusy = false;
            if (hasUpdate && info != null) {
                addLog("새 버전 v" + info.versionName + " 발견");
                if (Prefs.integer(this, Prefs.UPDATE_LAST_NOTIFIED, 0) != info.versionCode) {
                    Prefs.putInt(this, Prefs.UPDATE_LAST_NOTIFIED, info.versionCode);
                    UpdateManager.notifyUpdate(this, info);
                }
            }
        });
    }

    // ===================== logging =====================

    private static final SimpleDateFormat TM = new SimpleDateFormat("HH:mm:ss", Locale.KOREA);

    private void addLog(String s) {
        String line = TM.format(new Date()) + " " + s;
        lastEvent = line;
        synchronized (LOG) {
            LOG.addLast(line);
            while (LOG.size() > 120) LOG.removeFirst();
        }
    }
}
