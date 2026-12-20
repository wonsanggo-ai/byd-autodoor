package com.wonsa.bydautodoor;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Scan, register and calibrate auxiliary Bluetooth beacons placed around the car. */
public class BeaconRegisterActivity extends Activity {
    private static final int BG = Color.parseColor("#0B111C");
    private static final int CARD = Color.parseColor("#141D2E");
    private static final int STROKE = Color.parseColor("#24324A");
    private static final int INPUT = Color.parseColor("#0E1624");
    private static final int TEXT = Color.parseColor("#E8EEF7");
    private static final int SUB = Color.parseColor("#93A4BD");
    private static final int ACCENT = Color.parseColor("#4C9AFF");
    private static final int GREEN = Color.parseColor("#35D07F");
    private static final int AMBER = Color.parseColor("#FFB020");
    private static final int RED = Color.parseColor("#FF5A5A");
    private static final UUID CMD_SVC = UUID.fromString(Protocol.CMD_SERVICE_UUID);

    private static final class Cand {
        String key;
        boolean isIBeacon;
        String uuid = "";
        int major, minor;
        String mac = "";
        String name = "";
        int rssi = -127;
        int smooth = -127;
        long lastSeen = 0;
        boolean factory = false;
        boolean registered = false;
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, Cand> candidates = new LinkedHashMap<>();
    private List<AuxBeacon> beacons = new ArrayList<>();
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private ScanCallback scanCallback;
    private boolean scanning = false;
    private long scanStartedAt = 0;

    private String selKey = "";
    private String selSlot = "";
    private String measureKey = "";

    private TextView tvPerms, tvScanStatus, tvSelected, tvLiveRssi, tvSlot, tvFactoryWarn, tvRegistered, tvMeasureTitle, tvMeasureRssi, tvMeasureRecords;
    private Button btnScan, btnSave, btnMeasureAdd, btnMeasureClear;
    private EditText etName, etMemo, etMeasureLabel;
    private LinearLayout llCandidates, llRegistered;
    private CarDiagramView diagram;
    private long lastListRebuild = 0;

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            try {
                refresh();
            } catch (Throwable ignored) {
            }
            ui.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        beacons = AuxBeacon.load(this);
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = bm != null ? bm.getAdapter() : BluetoothAdapter.getDefaultAdapter();
        scanCallback = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult result) {
                ui.post(() -> handleResult(result));
            }

            @Override
            public void onScanFailed(int errorCode) {
                ui.post(() -> {
                    scanning = false;
                    if (tvScanStatus != null) {
                        tvScanStatus.setTextColor(RED);
                        tvScanStatus.setText("스캔 실패 (코드 " + errorCode + ")");
                    }
                });
            }
        };
        refreshRegistered();
        refreshForm();
        refreshPerms();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(loop);
        ui.post(loop);
        if (hasBtPermissions()) startScan();
        else refreshPerms();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(loop);
        stopScan();
    }

    // ===================== UI building =====================

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        c.setPadding(p, p, p, p);
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(16));
        g.setStroke(dp(1), STROKE);
        c.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(12));
        c.setLayoutParams(lp);
        return c;
    }

    private TextView sectionTitle(String s) {
        TextView t = tv(s, 13, ACCENT, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(10));
        t.setLayoutParams(lp);
        return t;
    }

    private Button button(String text, int bg, Runnable r) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(Color.WHITE);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(dp(10));
        b.setBackground(g);
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        b.setMinHeight(dp(42));
        b.setOnClickListener(v -> r.run());
        return b;
    }

    private EditText edit(String hint, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Color.parseColor("#5F7190"));
        e.setTextColor(TEXT);
        e.setTextSize(14);
        e.setInputType(inputType);
        e.setSingleLine(true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(INPUT);
        g.setCornerRadius(dp(10));
        g.setStroke(dp(1), STROKE);
        e.setBackground(g);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        e.setLayoutParams(lp);
        return e;
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, dp(32));
        scroll.addView(root);

        root.addView(tv("보조 비콘 등록·측정", 24, TEXT, true));
        TextView sub = tv("차에 단 블루투스 태그(보조 비콘)를 자리별로 등록하고, 서 있는 곳마다 신호를 재 둡니다. 재 둔 기록은 메인의 신호 막대와 내 위치 추정에 쓰여요. 이탈 보류·접근 보조는 메인 화면의 '보조 비콘 판정'에서 켜요.", 12, SUB, false);
        sub.setPadding(0, dp(6), 0, dp(12));
        root.addView(sub);

        tvPerms = tv("", 13, AMBER, false);
        root.addView(tvPerms);
        Button bPerm = button("블루투스 권한 요청", Color.parseColor("#24324A"), this::requestBtPermissions);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.setMargins(0, dp(6), 0, dp(8));
        bPerm.setLayoutParams(plp);
        root.addView(bPerm);

        // --- scan ---
        root.addView(sectionTitle("1. 주변 비콘 찾기"));
        LinearLayout cScan = card();
        btnScan = button("주변 비콘 스캔 시작", Color.parseColor("#1F6FEB"), this::toggleScan);
        cScan.addView(btnScan);
        tvScanStatus = tv("스캔을 시작하면 차에 붙인 태그가 목록에 나타납니다.", 12, SUB, false);
        tvScanStatus.setPadding(0, dp(8), 0, dp(4));
        cScan.addView(tvScanStatus);
        llCandidates = new LinearLayout(this);
        llCandidates.setOrientation(LinearLayout.VERTICAL);
        cScan.addView(llCandidates);
        root.addView(cScan);

        // --- register form ---
        root.addView(sectionTitle("2. 선택한 비콘 등록"));
        LinearLayout cForm = card();
        tvSelected = tv("위 목록에서 비콘을 탭하세요.", 14, AMBER, true);
        cForm.addView(tvSelected);
        tvLiveRssi = tv("", 13, SUB, false);
        tvLiveRssi.setPadding(0, dp(4), 0, dp(6));
        cForm.addView(tvLiveRssi);

        cForm.addView(tv("이름", 12, SUB, false));
        etName = edit("예: 키트, 트렁크 태그", InputType.TYPE_CLASS_TEXT);
        cForm.addView(etName);

        cForm.addView(tv("설치 자리 — 아래 차 그림에서 탭하세요", 12, SUB, false));
        tvSlot = tv("선택한 자리: 없음", 14, TEXT, true);
        tvSlot.setPadding(0, dp(6), 0, dp(4));
        cForm.addView(tvSlot);
        diagram = new CarDiagramView(this);
        cForm.addView(diagram);
        diagram.setPickMode(true, selSlot, slot -> {
            selSlot = slot;
            tvSlot.setText("선택한 자리: " + AuxBeacon.slotLabel(slot) + " (" + slot + ")");
        });

        cForm.addView(tv("위치 메모 (선택)", 12, SUB, false));
        etMemo = edit("예: 운전석 도어 B필러 아래 / 트렁크 좌측 내벽", InputType.TYPE_CLASS_TEXT);
        cForm.addView(etMemo);

        tvFactoryWarn = tv("공장 기본 식별값이라 이웃 차·집 태그와 겹칠 수 있어, 이탈 보류에만 쓰고 접근 보조에는 쓰지 않아요.", 12, AMBER, false);
        tvFactoryWarn.setPadding(0, dp(4), 0, dp(4));
        tvFactoryWarn.setVisibility(View.GONE);
        cForm.addView(tvFactoryWarn);

        btnSave = button("이 비콘 등록 저장", Color.parseColor("#1F6FEB"), this::saveSelection);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(0, dp(6), 0, 0);
        btnSave.setLayoutParams(slp);
        cForm.addView(btnSave);
        root.addView(cForm);

        // --- registered list ---
        root.addView(sectionTitle("3. 등록된 보조 비콘"));
        LinearLayout cReg = card();
        tvRegistered = tv("등록된 비콘이 없습니다.", 13, SUB, false);
        cReg.addView(tvRegistered);
        llRegistered = new LinearLayout(this);
        llRegistered.setOrientation(LinearLayout.VERTICAL);
        cReg.addView(llRegistered);
        root.addView(cReg);

        // --- measurement ---
        root.addView(sectionTitle("4. 신호 측정 (위치 추정 보정)"));
        LinearLayout cMeas = card();
        tvMeasureTitle = tv("측정할 비콘을 아래 목록에서 '측정'으로 선택하세요.", 14, AMBER, true);
        cMeas.addView(tvMeasureTitle);
        tvMeasureRssi = tv("", 20, TEXT, true);
        tvMeasureRssi.setPadding(0, dp(6), 0, dp(2));
        cMeas.addView(tvMeasureRssi);
        TextView mHint = tv("자리별로 한 번씩 재 주세요. 서 있는 곳 이름을 적고 '현재 신호 기록'을 누르면 저장됩니다.", 12, SUB, false);
        cMeas.addView(mHint);
        etMeasureLabel = edit("측정 위치 (예: 운전석 문 앞 1m, 트렁크 뒤 1m)", InputType.TYPE_CLASS_TEXT);
        cMeas.addView(etMeasureLabel);
        LinearLayout mRow = new LinearLayout(this);
        mRow.setOrientation(LinearLayout.HORIZONTAL);
        btnMeasureAdd = button("현재 신호 기록", Color.parseColor("#1F6FEB"), this::addSample);
        btnMeasureClear = button("기록 지우기", Color.parseColor("#24324A"), this::clearSamples);
        btnMeasureAdd.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.setMargins(dp(8), 0, 0, 0);
        btnMeasureClear.setLayoutParams(clp);
        mRow.addView(btnMeasureAdd);
        mRow.addView(btnMeasureClear);
        cMeas.addView(mRow);
        tvMeasureRecords = tv("측정 기록 없음", 12, SUB, false);
        tvMeasureRecords.setPadding(0, dp(8), 0, 0);
        tvMeasureRecords.setTypeface(Typeface.MONOSPACE);
        cMeas.addView(tvMeasureRecords);
        root.addView(cMeas);

        return scroll;
    }

    // ===================== permissions =====================

    private boolean hasBtPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return checkSelfPermission("android.permission.BLUETOOTH_SCAN") == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestBtPermissions() {
        List<String> l = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            l.add("android.permission.BLUETOOTH_SCAN");
            l.add("android.permission.BLUETOOTH_CONNECT");
        } else {
            l.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            l.add("android.permission.POST_NOTIFICATIONS");
        }
        requestPermissions(l.toArray(new String[0]), 88);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refreshPerms();
        if (hasBtPermissions() && !scanning) startScan();
    }

    private void refreshPerms() {
        if (tvPerms == null) return;
        boolean ok = hasBtPermissions();
        tvPerms.setText(ok ? "블루투스 권한: 허용 ✓" : "블루투스 권한이 필요합니다. 권한을 허용한 뒤 다시 시도하세요.");
        tvPerms.setTextColor(ok ? GREEN : AMBER);
    }

    // ===================== BLE scanning =====================

    private void toggleScan() {
        if (scanning) stopScan();
        else startScan();
    }

    private void startScan() {
        if (!hasBtPermissions()) {
            refreshPerms();
            Toast.makeText(this, "블루투스 권한을 먼저 허용하세요", Toast.LENGTH_SHORT).show();
            return;
        }
        if (adapter == null) {
            tvScanStatus.setTextColor(RED);
            tvScanStatus.setText("이 폰에는 블루투스가 없습니다.");
            return;
        }
        try {
            if (!adapter.isEnabled()) {
                tvScanStatus.setTextColor(RED);
                tvScanStatus.setText("블루투스가 꺼져 있습니다. 블루투스를 켠 뒤 다시 시도하세요.");
                return;
            }
            scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) {
                tvScanStatus.setTextColor(RED);
                tvScanStatus.setText("블루투스 스캐너를 열 수 없습니다.");
                return;
            }
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .setReportDelay(0)
                    .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                    .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
                    .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                    .build();
            scanner.startScan((List<ScanFilter>) null, settings, scanCallback);
            scanning = true;
            scanStartedAt = System.currentTimeMillis();
            btnScan.setText("스캔 중지");
            tvScanStatus.setTextColor(ACCENT);
        } catch (Throwable t) {
            scanning = false;
            tvScanStatus.setTextColor(RED);
            tvScanStatus.setText("스캔 시작 실패: " + t.getMessage());
        }
    }

    private void stopScan() {
        try {
            if (adapter != null && scanner != null && scanCallback != null) scanner.stopScan(scanCallback);
        } catch (Throwable ignored) {
        }
        scanning = false;
        if (btnScan != null) btnScan.setText("주변 비콘 스캔 시작");
        if (tvScanStatus != null && tvScanStatus.getCurrentTextColor() == ACCENT) {
            tvScanStatus.setTextColor(SUB);
            tvScanStatus.setText("스캔 중지됨 — 등록할 비콘을 찾았다면 목록에서 탭하세요.");
        }
    }

    private void handleResult(ScanResult result) {
        if (result == null || result.getDevice() == null) return;
        try {
            long wall = System.currentTimeMillis();
            ScanRecord rec = result.getScanRecord();
            String addr = result.getDevice().getAddress();
            int rssi = result.getRssi();
            String name = null;
            try {
                name = result.getDevice().getName();
            } catch (Throwable ignored) {
            }
            if ((name == null || name.isEmpty()) && rec != null) name = rec.getDeviceName();
            boolean relayCmd = false;
            if (rec != null && rec.getServiceUuids() != null) {
                for (ParcelUuid pu : rec.getServiceUuids()) {
                    if (pu != null && CMD_SVC.equals(pu.getUuid())) relayCmd = true;
                }
            }
            String vin = Prefs.str(this, Prefs.VIN, "");
            byte[] data = rec != null && rec.getManufacturerSpecificData() != null ? rec.getManufacturerSpecificData(0x004C) : null;
            Protocol.RawIBeacon ib = Protocol.parseAnyIBeacon(data, rssi);
            if (ib != null) {
                if (ib.isRelayLike(vin)) return; // head-unit relay beacon is not an aux tag
                String key = AuxBeacon.ibeaconKey(ib.uuidString, ib.major, ib.minor);
                Cand c = candidates.get(key);
                if (c == null) {
                    c = new Cand();
                    c.key = key;
                    c.isIBeacon = true;
                    c.uuid = ib.uuidString;
                    c.major = ib.major;
                    c.minor = ib.minor;
                    c.factory = AuxBeacon.isFactoryUuid(ib.uuidString);
                    c.registered = AuxBeacon.find(beacons, key) != null;
                    candidates.put(key, c);
                }
                if (name != null && !name.isEmpty() && c.name.isEmpty()) c.name = name;
                c.mac = addr;
                touch(c, rssi, wall);
            } else {
                // non-iBeacon tag: only show named devices (and never the relay command channel)
                if (relayCmd) return;
                if (name == null || name.isEmpty()) return;
                if (addr == null || addr.isEmpty()) return;
                String key = AuxBeacon.macKey(addr);
                Cand c = candidates.get(key);
                if (c == null) {
                    c = new Cand();
                    c.key = key;
                    c.isIBeacon = false;
                    c.mac = addr;
                    c.name = name;
                    c.registered = AuxBeacon.find(beacons, key) != null;
                    candidates.put(key, c);
                }
                if (name != null && !name.isEmpty()) c.name = name;
                touch(c, rssi, wall);
            }
        } catch (Throwable ignored) {
        }
    }

    private void touch(Cand c, int rssi, long wall) {
        if (c.lastSeen == 0) c.smooth = rssi;
        else c.smooth = (int) Math.round(0.3 * rssi + 0.7 * c.smooth);
        c.rssi = rssi;
        c.lastSeen = wall;
    }

    // ===================== selection / registration =====================

    private void rebuildCandidates() {
        long wall = System.currentTimeMillis();
        List<Cand> list = new ArrayList<>();
        for (Cand c : candidates.values()) {
            if (wall - c.lastSeen <= 30000) list.add(c);
        }
        Collections.sort(list, (a, b) -> Integer.compare(b.smooth, a.smooth));
        llCandidates.removeAllViews();
        if (list.isEmpty()) {
            TextView t = tv(scanning ? "아직 발견된 비콘이 없습니다…" : "스캔된 비콘이 없습니다. '주변 비콘 스캔'을 눌러 주세요.", 13, SUB, false);
            t.setPadding(0, dp(8), 0, dp(4));
            llCandidates.addView(t);
            return;
        }
        int shown = 0;
        for (Cand c : list) {
            if (shown++ >= 20) break;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            int p = dp(10);
            row.setPadding(p, p, p, p);
            GradientDrawable g = new GradientDrawable();
            g.setColor(c.key.equals(selKey) ? Color.parseColor("#1B3358") : Color.parseColor("#0E1624"));
            g.setCornerRadius(dp(10));
            g.setStroke(dp(1), c.key.equals(selKey) ? ACCENT : STROKE);
            row.setBackground(g);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, dp(4), 0, dp(4));
            row.setLayoutParams(rlp);

            String title;
            if (c.isIBeacon) {
                String u = c.uuid.length() >= 8 ? c.uuid.substring(0, 8) : c.uuid;
                title = (c.name.isEmpty() ? "" : c.name + " · ") + "iBeacon " + u + "… · " + c.major + "/" + c.minor;
            } else {
                title = c.name;
            }
            row.addView(tv(title, 14, TEXT, true));
            String flags = "";
            if (c.factory) flags += " · 공장 기본 식별값";
            if (c.registered) flags += " · 등록됨";
            row.addView(tv("RSSI " + c.smooth + " dBm · " + c.mac + flags, 12, c.factory ? AMBER : SUB, false));
            row.setOnClickListener(v -> selectCandidate(c));
            llCandidates.addView(row);
        }
    }

    private void selectCandidate(Cand c) {
        selKey = c.key;
        AuxBeacon existing = AuxBeacon.find(beacons, c.key);
        if (existing != null) {
            selSlot = existing.slot == null ? "" : existing.slot;
            etName.setText(existing.name);
            etMemo.setText(existing.memo);
            measureKey = existing.key;
        } else {
            selSlot = "";
            String defName = c.name != null && !c.name.isEmpty() ? c.name : ("보조 비콘 " + (beacons.size() + 1));
            etName.setText(defName);
            etMemo.setText("");
        }
        refreshForm();
        refreshMeasure();
    }

    private void refreshForm() {
        if (tvSelected == null) return;
        Cand c = candidates.get(selKey);
        AuxBeacon existing = AuxBeacon.find(beacons, selKey);
        if (c == null && existing == null) {
            tvSelected.setText("위 목록에서 비콘을 탭하세요.");
            tvSelected.setTextColor(AMBER);
            tvFactoryWarn.setVisibility(View.GONE);
            diagram.setPickMode(true, selSlot, slot -> {
                selSlot = slot;
                tvSlot.setText("선택한 자리: " + AuxBeacon.slotLabel(slot) + " (" + slot + ")");
            });
            btnSave.setText("이 비콘 등록 저장");
        } else {
            boolean factory = (c != null && c.factory) || (existing != null && existing.factoryDefault);
            tvSelected.setTextColor(ACCENT);
            tvSelected.setText((existing != null ? "등록된 비콘 수정" : "새 비콘 등록") + " · " + (c != null ? shortCand(c) : existing.shortId()));
            tvFactoryWarn.setVisibility(factory ? View.VISIBLE : View.GONE);
            btnSave.setText(existing != null ? "수정 저장" : "이 비콘 등록 저장");
        }
        tvSlot.setText("선택한 자리: " + (selSlot.isEmpty() ? "없음" : AuxBeacon.slotLabel(selSlot) + " (" + selSlot + ")"));
    }

    private String shortCand(Cand c) {
        if (c.isIBeacon) {
            String u = c.uuid.length() >= 8 ? c.uuid.substring(0, 8) : c.uuid;
            return "iBeacon " + u + "… " + c.major + "/" + c.minor;
        }
        return c.name + " (" + c.mac + ")";
    }

    private void saveSelection() {
        Cand c = candidates.get(selKey);
        AuxBeacon existing = AuxBeacon.find(beacons, selKey);
        if (c == null && existing == null) {
            Toast.makeText(this, "먼저 목록에서 비콘을 선택하세요", Toast.LENGTH_SHORT).show();
            return;
        }
        String name = etName.getText().toString().trim();
        if (name.isEmpty()) {
            Toast.makeText(this, "비콘 이름을 입력하세요", Toast.LENGTH_SHORT).show();
            return;
        }
        if (selSlot == null || selSlot.isEmpty()) {
            Toast.makeText(this, "차 그림에서 설치 자리를 선택하세요", Toast.LENGTH_SHORT).show();
            return;
        }
        AuxBeacon b = existing != null ? existing : new AuxBeacon();
        if (existing == null) {
            b.key = selKey;
            if (c != null) {
                b.isIBeacon = c.isIBeacon;
                b.uuid = c.uuid;
                b.major = c.major;
                b.minor = c.minor;
                b.mac = c.mac;
                b.factoryDefault = c.factory;
            } else {
                b.factoryDefault = AuxBeacon.isFactoryUuid(b.uuid);
            }
            beacons.add(b);
        }
        if (c != null) {
            b.isIBeacon = c.isIBeacon;
            if (c.isIBeacon) {
                b.uuid = c.uuid;
                b.major = c.major;
                b.minor = c.minor;
            }
            b.mac = c.mac;
            b.factoryDefault = c.factory;
        }
        b.name = name;
        b.slot = selSlot;
        b.memo = etMemo.getText().toString().trim();
        AuxBeacon.save(this, beacons);
        if (measureKey.isEmpty()) measureKey = b.key;
        for (Cand x : candidates.values()) {
            if (x.key.equals(selKey)) x.registered = true;
        }
        Toast.makeText(this, existing != null ? "보조 비콘 정보를 수정했습니다" : "보조 비콘을 등록했습니다", Toast.LENGTH_SHORT).show();
        notifyServiceApply();
        refreshRegistered();
        refreshForm();
        refreshMeasure();
    }

    private void notifyServiceApply() {
        if (AutoDoorService.running) {
            try {
                startService(new Intent(this, AutoDoorService.class).setAction(AutoDoorService.ACTION_APPLY));
            } catch (Throwable ignored) {
            }
        }
    }

    private void refreshRegistered() {
        if (llRegistered == null) return;
        llRegistered.removeAllViews();
        if (beacons.isEmpty()) {
            tvRegistered.setText("등록된 보조 비콘이 없습니다. 위에서 비콘을 찾아 그림의 자리와 함께 등록하세요.");
            tvRegistered.setTextColor(SUB);
            return;
        }
        tvRegistered.setText("총 " + beacons.size() + "개 · 자리를 탭하면 위치가 표시되고, '수정'으로 이름·자리를 바꿀 수 있어요.");
        tvRegistered.setTextColor(SUB);
        for (AuxBeacon b : beacons) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            int p = dp(10);
            row.setPadding(p, p, p, p);
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.parseColor("#0E1624"));
            g.setCornerRadius(dp(10));
            g.setStroke(dp(1), STROKE);
            row.setBackground(g);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, dp(6), 0, 0);
            row.setLayoutParams(rlp);

            row.addView(tv(b.displayName() + " · " + AuxBeacon.slotLabel(b.slot), 14, TEXT, true));
            String line2 = b.shortId() + (b.factoryDefault ? " · 공장 기본 식별값(이탈 보류 전용)" : "") + " · 측정 " + b.samples.size() + "개";
            row.addView(tv(line2, 12, b.factoryDefault ? AMBER : SUB, false));
            if (b.memo != null && !b.memo.isEmpty()) row.addView(tv("위치 메모: " + b.memo, 12, SUB, false));

            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            Button bEdit = button("수정", Color.parseColor("#24324A"), () -> {
                if (!candidates.containsKey(b.key)) {
                    Cand c = new Cand();
                    c.key = b.key;
                    c.isIBeacon = b.isIBeacon;
                    c.uuid = b.uuid;
                    c.major = b.major;
                    c.minor = b.minor;
                    c.mac = b.mac;
                    c.name = b.name;
                    c.factory = b.factoryDefault;
                    c.registered = true;
                    candidates.put(b.key, c);
                }
                selectCandidate(candidates.get(b.key));
                Toast.makeText(this, "아래 등록 화면에서 이름·자리를 바꾼 뒤 '수정 저장'을 누르세요", Toast.LENGTH_SHORT).show();
            });
            Button bMeas = button("측정", Color.parseColor("#24324A"), () -> {
                measureKey = b.key;
                refreshMeasure();
                Toast.makeText(this, b.displayName() + " 신호 측정을 시작합니다", Toast.LENGTH_SHORT).show();
            });
            Button bDel = button("삭제", Color.parseColor("#4A2431"), () -> confirmDelete(b));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            blp.setMargins(0, dp(8), dp(6), 0);
            bEdit.setLayoutParams(blp);
            LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            blp2.setMargins(0, dp(8), dp(6), 0);
            bMeas.setLayoutParams(blp2);
            LinearLayout.LayoutParams blp3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            blp3.setMargins(0, dp(8), 0, 0);
            bDel.setLayoutParams(blp3);
            btns.addView(bEdit);
            btns.addView(bMeas);
            btns.addView(bDel);
            row.addView(btns);
            llRegistered.addView(row);
        }
    }

    private void confirmDelete(AuxBeacon b) {
        new AlertDialog.Builder(this)
                .setTitle("보조 비콘 삭제")
                .setMessage("이 비콘을 목록에서 지울까요? 지난 측정 기록은 남아요.\n\n" + b.displayName() + " · " + AuxBeacon.slotLabel(b.slot))
                .setPositiveButton("지우기", (d, w) -> {
                    beacons.remove(b);
                    AuxBeacon.save(this, beacons);
                    if (b.key.equals(measureKey)) measureKey = "";
                    notifyServiceApply();
                    refreshRegistered();
                    refreshMeasure();
                    Toast.makeText(this, "목록에서 지웠습니다", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    // ===================== measurement =====================

    private void refreshMeasure() {
        if (tvMeasureTitle == null) return;
        AuxBeacon b = AuxBeacon.find(beacons, measureKey);
        if (b == null) {
            tvMeasureTitle.setText("측정할 비콘을 아래 목록에서 '측정'으로 선택하세요.");
            tvMeasureTitle.setTextColor(AMBER);
            tvMeasureRssi.setText("");
            tvMeasureRecords.setText("측정 기록 없음");
            return;
        }
        tvMeasureTitle.setText("측정 중: " + b.displayName() + " · " + AuxBeacon.slotLabel(b.slot));
        tvMeasureTitle.setTextColor(ACCENT);
        Cand c = candidates.get(b.key);
        long wall = System.currentTimeMillis();
        if (c == null || wall - c.lastSeen > 5000) {
            tvMeasureRssi.setText("신호 없음 (비콘 가까이에서 스캔 중인지 확인)");
            tvMeasureRssi.setTextColor(SUB);
        } else {
            tvMeasureRssi.setText("현재 신호 " + c.smooth + " dBm · " + String.format(Locale.ROOT, "%.1f초 전", (wall - c.lastSeen) / 1000.0));
            tvMeasureRssi.setTextColor(c.smooth >= -65 ? GREEN : TEXT);
        }
        if (b.samples.isEmpty()) {
            tvMeasureRecords.setText("측정 기록 없음");
        } else {
            int sum = 0;
            for (AuxBeacon.Sample s : b.samples) sum += s.rssi;
            int avg = Math.round((float) sum / b.samples.size());
            StringBuilder sb = new StringBuilder();
            sb.append("기록 ").append(b.samples.size()).append("개 · 평균 ").append(avg).append(" dBm\n");
            SimpleDateFormat f = new SimpleDateFormat("HH:mm:ss", Locale.KOREA);
            int n = 0;
            for (int i = b.samples.size() - 1; i >= 0 && n < 12; i--, n++) {
                AuxBeacon.Sample s = b.samples.get(i);
                sb.append(f.format(new Date(s.t))).append(" · ")
                        .append(s.label.isEmpty() ? "(위치 미입력)" : s.label)
                        .append(" · ").append(s.rssi).append(" dBm\n");
            }
            tvMeasureRecords.setText(sb.toString().trim());
        }
    }

    private void addSample() {
        AuxBeacon b = AuxBeacon.find(beacons, measureKey);
        if (b == null) {
            Toast.makeText(this, "먼저 등록된 비콘을 '측정'으로 선택하세요", Toast.LENGTH_SHORT).show();
            return;
        }
        Cand c = candidates.get(b.key);
        long wall = System.currentTimeMillis();
        if (c == null || wall - c.lastSeen > 5000) {
            Toast.makeText(this, "비콘 신호를 받지 못해 저장하지 않았어요. 블루투스와 위치 권한, 태그 배터리를 확인해 주세요.", Toast.LENGTH_LONG).show();
            return;
        }
        String label = etMeasureLabel.getText().toString().trim();
        b.samples.add(new AuxBeacon.Sample(wall, c.smooth, label));
        while (b.samples.size() > 100) b.samples.remove(0);
        AuxBeacon.save(this, beacons);
        refreshRegistered();
        refreshMeasure();
        Toast.makeText(this, "기록 저장: " + (label.isEmpty() ? "-" : label) + " · " + c.smooth + " dBm", Toast.LENGTH_SHORT).show();
    }

    private void clearSamples() {
        AuxBeacon b = AuxBeacon.find(beacons, measureKey);
        if (b == null) {
            Toast.makeText(this, "측정할 비콘을 먼저 선택하세요", Toast.LENGTH_SHORT).show();
            return;
        }
        if (b.samples.isEmpty()) {
            Toast.makeText(this, "지울 측정 기록이 없습니다", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("측정 기록 지우기")
                .setMessage("이 차의 보조 비콘 측정 기록을 모두 지울까요?\n(" + b.displayName() + " · " + b.samples.size() + "개)")
                .setPositiveButton("지우기", (d, w) -> {
                    b.samples.clear();
                    AuxBeacon.save(this, beacons);
                    refreshRegistered();
                    refreshMeasure();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    // ===================== periodic refresh =====================

    private void refresh() {
        long wall = System.currentTimeMillis();
        if (scanning) {
            int n = 0;
            for (Cand c : candidates.values()) if (wall - c.lastSeen <= 30000) n++;
            tvScanStatus.setTextColor(ACCENT);
            tvScanStatus.setText("검색 중… 발견 " + n + "개 · " + ((wall - scanStartedAt) / 1000) + "초 경과");
            btnScan.setText("스캔 중지");
        }
        if (wall - lastListRebuild >= 600) {
            lastListRebuild = wall;
            rebuildCandidates();
        }
        Cand sel = candidates.get(selKey);
        if (sel != null && wall - sel.lastSeen <= 5000) {
            tvLiveRssi.setText("선택한 비콘 신호: " + sel.smooth + " dBm · " + String.format(Locale.ROOT, "%.1f초 전", (wall - sel.lastSeen) / 1000.0));
        } else if (!selKey.isEmpty()) {
            tvLiveRssi.setText("선택한 비콘 신호: 없음 (스캔 중인지 확인)");
        } else {
            tvLiveRssi.setText("");
        }
        refreshPerms();
        refreshMeasure();
    }
}
