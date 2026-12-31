package com.wonsa.bydautodoor;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    private static final int BG = Ui.BG_TOP;
    private static final int CARD = Ui.CARD;
    private static final int STROKE = Ui.STROKE;
    private static final int INPUT = Ui.INPUT;
    private static final int TEXT = Ui.TEXT;
    private static final int SUB = Ui.SUB;
    private static final int ACCENT = Ui.ACCENT;
    private static final int GREEN = Ui.GREEN;
    private static final int AMBER = Ui.AMBER;
    private static final int RED = Ui.RED;

    private interface Fmt {
        String f(int v);
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean rebuilding = false;

    private TextView tvService, tvPairInfo, tvPhase, tvDetail, tvLogs, tvManual, tvPerms;
    private TextView tvAuxSummary;
    private CarDiagramView carDiagram;
    private LinearLayout cUpdate;
    private TextView tvUpdateTitle, tvUpdateNotes, tvUpdateStatus, tvAppInfo;
    private Button btnUpdateNow;
    private UpdateManager.Info updateInfo;
    private boolean updating = false;
    private Switch swService;
    private EditText etVin, etIp, etCode;
    private Button btnQr, btnSync, btnManualPair, btnCode, btnUnlock, btnLock;

    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            try {
                refreshUi();
            } catch (Throwable ignored) {
            }
            ui.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildRoot());
        ui.post(poller);
        if (!hasAllPermissions() && !Prefs.bool(this, "asked_perms_v2", false)) {
            Prefs.putBool(this, "asked_perms_v2", true);
            ui.postDelayed(this::requestMissingPermissions, 700);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Prefs.serviceOn(this) && !AutoDoorService.running) {
            startForegroundServiceCompat(new Intent(this, AutoDoorService.class).setAction(AutoDoorService.ACTION_START));
        }
        ui.removeCallbacks(poller);
        ui.post(poller);
        checkForUpdate(false, false);
        resumePendingUpdate();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(poller);
    }

    // ===================== UI building =====================

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Ui.font(bold));
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = dp(18);
        c.setPadding(p, p, p, p);
        Ui.card(this, c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(14));
        c.setLayoutParams(lp);
        return c;
    }

    private View sectionTitle(String s) {
        return Ui.section(this, s);
    }

    private Button button(String text, int bg, Runnable onClick) {
        Button b = new Button(this);
        b.setText(text);
        Ui.styleButton(this, b, bg);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private EditText edit(String hint, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(inputType);
        e.setSingleLine(true);
        Ui.edit(this, e);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(7), 0, dp(7));
        e.setLayoutParams(lp);
        return e;
    }

    private Switch switchRow(LinearLayout parent, String label, String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));
        TextView t = tv(label, 15, TEXT, false);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        Ui.switchStyle(this, sw);
        sw.setChecked(Prefs.bool(this, key, def));
        sw.setOnCheckedChangeListener((b, checked) -> {
            if (rebuilding) return;
            Prefs.putBool(MainActivity.this, key, checked);
            if (!Prefs.SERVICE_ON.equals(key)) applySettings();
        });
        row.addView(t);
        row.addView(sw);
        parent.addView(row);
        return sw;
    }

    private SeekBar slider(LinearLayout parent, String label, String key, int min, int max, int step, int def, Fmt fmt) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(12), 0, 0);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = tv(label, 13, SUB, false);
        l.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int stored = Prefs.integer(this, key, def);
        if (stored < min) stored = min;
        if (stored > max) stored = max;
        final int cur = stored;
        TextView v = tv(fmt.f(cur), 13, ACCENT, true);
        head.addView(l);
        head.addView(v);
        box.addView(head);

        SeekBar sb = new SeekBar(this);
        Ui.seekStyle(this, sb);
        sb.setPadding(0, dp(6), 0, 0);
        final int steps = (max - min) / step;
        sb.setMax(steps);
        sb.setProgress((cur - min) / step);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = min + progress * step;
                v.setText(fmt.f(val));
                Prefs.putInt(MainActivity.this, key, val);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                applySettings();
            }
        });
        box.addView(sb);
        parent.addView(box);
        return sb;
    }

    private View buildRoot() {
        ScrollView scroll = new ScrollView(this);
        Ui.rootBackground(scroll);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        root.setPadding(pad, dp(14), pad, dp(40));
        scroll.addView(root);

        // Header
        TextView kicker = tv("BYD SEALION 7", 11, Color.parseColor("#6F8FBF"), true);
        kicker.setLetterSpacing(0.18f);
        root.addView(kicker);
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = tv("AutoDoor", 30, TEXT, true);
        title.setLetterSpacing(-0.02f);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(title);
        TextView verChip = tv("v" + UpdateManager.currentVersionName(this), 12, Color.parseColor("#A9C4EA"), true);
        verChip.setBackground(Ui.round(this, Color.parseColor("#152640"), 999, Color.parseColor("#2B4266"), 1));
        verChip.setPadding(dp(12), dp(5), dp(12), dp(5));
        titleRow.addView(verChip);
        root.addView(titleRow);
        TextView sub = tv("근접 자동 문열림 · 자동 잠금", 13, SUB, false);
        sub.setPadding(0, dp(2), 0, dp(16));
        root.addView(sub);

        // Update banner (hidden unless a newer release exists)
        cUpdate = card();
        cUpdate.setBackground(Ui.grad(this, Color.parseColor("#1A3664"), Color.parseColor("#12264A"), 20, Color.parseColor("#4C9AFF"), 1.2f));
        cUpdate.setVisibility(View.GONE);
        tvUpdateTitle = tv("새 버전", 16, TEXT, true);
        cUpdate.addView(tvUpdateTitle);
        tvUpdateNotes = tv("", 13, SUB, false);
        tvUpdateNotes.setPadding(0, dp(6), 0, dp(4));
        cUpdate.addView(tvUpdateNotes);
        tvUpdateStatus = tv("", 13, ACCENT, true);
        tvUpdateStatus.setPadding(0, dp(2), 0, dp(6));
        cUpdate.addView(tvUpdateStatus);
        LinearLayout uRow = new LinearLayout(this);
        uRow.setOrientation(LinearLayout.HORIZONTAL);
        btnUpdateNow = button("지금 업데이트", Color.parseColor("#1F6FEB"), this::startUpdateFromUi);
        LinearLayout.LayoutParams u1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        u1.setMargins(0, 0, dp(6), 0);
        btnUpdateNow.setLayoutParams(u1);
        Button btnUpdateLater = button("나중에", Color.parseColor("#24324A"), () -> cUpdate.setVisibility(View.GONE));
        btnUpdateLater.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        uRow.addView(btnUpdateNow);
        uRow.addView(btnUpdateLater);
        cUpdate.addView(uRow);
        root.addView(cUpdate);

        root.addView(sectionTitle("서비스 상태"));
        LinearLayout cStatus = card();
        tvService = tv("○ BLE 감시 중지", 17, SUB, true);
        tvService.setLetterSpacing(0.01f);
        cStatus.addView(tvService);
        swService = new Switch(this);
        Ui.switchStyle(this, swService);
        LinearLayout svcRow = new LinearLayout(this);
        svcRow.setOrientation(LinearLayout.HORIZONTAL);
        svcRow.setGravity(Gravity.CENTER_VERTICAL);
        svcRow.setPadding(0, dp(12), 0, 0);
        TextView svcLabel = tv("BLE 감시 서비스 켜기", 15, TEXT, false);
        svcLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        swService.setChecked(Prefs.serviceOn(this));
        swService.setOnCheckedChangeListener((b, checked) -> {
            if (rebuilding) return;
            if (checked) {
                if (!hasAllPermissions()) {
                    rebuilding = true;
                    swService.setChecked(false);
                    rebuilding = false;
                    Toast.makeText(this, "블루투스·위치·알림 권한을 먼저 허용해 주세요", Toast.LENGTH_SHORT).show();
                    requestMissingPermissions();
                    return;
                }
                Prefs.putBool(this, Prefs.SERVICE_ON, true);
                startForegroundServiceCompat(new Intent(this, AutoDoorService.class).setAction(AutoDoorService.ACTION_START));
            } else {
                Prefs.putBool(this, Prefs.SERVICE_ON, false);
                stopServiceCompat();
            }
        });
        svcRow.addView(svcLabel);
        svcRow.addView(swService);
        cStatus.addView(svcRow);
        root.addView(cStatus);

        // Pairing
        root.addView(sectionTitle("릴레이 연결 (1회 등록)"));
        LinearLayout cPair = card();
        btnQr = button("QR 코드 스캔으로 연동 (헤드유닛 화면)", Color.parseColor("#2E7D32"), this::doQrScan);
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qrLp.setMargins(0, 0, 0, dp(6));
        btnQr.setLayoutParams(qrLp);
        cPair.addView(btnQr);
        TextView qrHint = tv("가장 간단한 방법: 헤드유닛 릴레이 화면의 '폰과 동기화 (QR)' 코드를 카메라로 비추면 바로 연동됩니다. 이 방법은 VIN 입력이 필요 없어요.", 12, SUB, false);
        qrHint.setPadding(0, 0, 0, dp(10));
        cPair.addView(qrHint);

        Button btnByd = button("BYD 계정 로그인으로 VIN 자동 가져오기", Color.parseColor("#24324A"), this::doBydLogin);
        LinearLayout.LayoutParams bydLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bydLp.setMargins(0, 0, 0, dp(10));
        btnByd.setLayoutParams(bydLp);
        cPair.addView(btnByd);

        cPair.addView(tv("차대번호(VIN) 17자리 — 선택 (QR 연동이면 비워도 됨)", 13, SUB, false));
        etVin = edit("예: LGXCE4CB0S0123456", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        etVin.setText(Prefs.str(this, Prefs.VIN, ""));
        cPair.addView(etVin);

        btnSync = button("릴레이와 동기화 (같은 Wi-Fi, VIN 필요)", Color.parseColor("#1F6FEB"), this::doMdnsPair);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.setMargins(0, dp(4), 0, 0);
        btnSync.setLayoutParams(bLp);
        cPair.addView(btnSync);
        TextView hint1 = tv("Wi-Fi 동기화: 헤드유닛의 릴레이 화면에서 '폰과 동기화'를 누른 뒤 60초 안에 실행하세요. 폰이 차 Wi-Fi/핫스팟에 연결되어 있어야 하고 VIN이 필요합니다. 릴레이 화면에 '서버 등록 중'이 보이면 차에 인터넷을 연결해 '서버 등록됨'이 될 때까지 잠시 기다리세요(자동 재시도).", 12, SUB, false);
        hint1.setPadding(0, dp(6), 0, dp(6));
        cPair.addView(hint1);

        LinearLayout ipRow = new LinearLayout(this);
        ipRow.setOrientation(LinearLayout.HORIZONTAL);
        ipRow.setGravity(Gravity.CENTER_VERTICAL);
        etIp = edit("릴레이 IP (예: 192.168.0.23)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        etIp.setText(Prefs.str(this, Prefs.LAST_RELAY_IP, ""));
        LinearLayout.LayoutParams ipLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ipLp.setMargins(0, dp(4), dp(8), dp(4));
        etIp.setLayoutParams(ipLp);
        btnManualPair = button("수동", Color.parseColor("#24324A"), this::doManualPair);
        ipRow.addView(etIp);
        ipRow.addView(btnManualPair);
        cPair.addView(ipRow);

        LinearLayout codeRow = new LinearLayout(this);
        codeRow.setOrientation(LinearLayout.HORIZONTAL);
        codeRow.setGravity(Gravity.CENTER_VERTICAL);
        etCode = edit("linklock://pair?d=…&k=…", InputType.TYPE_CLASS_TEXT);
        LinearLayout.LayoutParams codeLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        codeLp.setMargins(0, dp(4), dp(8), dp(4));
        etCode.setLayoutParams(codeLp);
        btnCode = button("코드 등록", Color.parseColor("#24324A"), this::doCodePair);
        codeRow.addView(etCode);
        codeRow.addView(btnCode);
        cPair.addView(codeRow);

        tvPairInfo = tv("미등록", 13, AMBER, false);
        tvPairInfo.setPadding(0, dp(8), 0, 0);
        cPair.addView(tvPairInfo);
        root.addView(cPair);

        // Live status
        root.addView(sectionTitle("실시간 근접 상태"));
        LinearLayout cLive = card();
        tvPhase = tv("서비스 꺼짐", 22, TEXT, true);
        cLive.addView(tvPhase);
        tvDetail = tv("서비스를 켜면 실시간 상태가 표시됩니다.", 13, SUB, false);
        tvDetail.setPadding(0, dp(6), 0, 0);
        cLive.addView(tvDetail);
        root.addView(cLive);

        // Auxiliary beacons (placement + live signal)
        root.addView(sectionTitle("보조 비콘 (차량 설치 위치)"));
        LinearLayout cAux = card();
        carDiagram = new CarDiagramView(this);
        cAux.addView(carDiagram);
        tvAuxSummary = tv("등록된 보조 비콘이 없습니다.", 13, SUB, false);
        tvAuxSummary.setPadding(0, dp(8), 0, dp(4));
        cAux.addView(tvAuxSummary);
        Button bAuxReg = button("보조 비콘 등록·측정", Color.parseColor("#1F6FEB"), () -> {
            try {
                startActivity(new Intent(MainActivity.this, BeaconRegisterActivity.class));
            } catch (Throwable t) {
                Toast.makeText(MainActivity.this, "화면을 열 수 없습니다: " + t.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams auxLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        auxLp.setMargins(0, dp(6), 0, 0);
        bAuxReg.setLayoutParams(auxLp);
        cAux.addView(bAuxReg);
        root.addView(cAux);

        // Automation
        root.addView(sectionTitle("근접 자동화 설정"));
        LinearLayout cAuto = card();
        switchRow(cAuto, "가까워지면 자동으로 문 열기(해제)", Prefs.AUTO_UNLOCK, true);
        switchRow(cAuto, "멀어지면 자동으로 문 잠금", Prefs.AUTO_LOCK, true);
        switchRow(cAuto, "이미 열려 있으면 해제 명령 생략", Prefs.ONLY_IF_LOCKED, true);
        switchRow(cAuto, "운전 중에는 자동 동작 안 함", Prefs.SKIP_DRIVING, true);
        switchRow(cAuto, "차량 블루투스 연결 중엔 자동 잠금 안 함", Prefs.SKIP_LOCK_WHEN_BT, true);
        cAuto.addView(tv("감도/시간 조정", 13, SUB, true));
        slider(cAuto, "근접 기준 세기 (이 값 이상이면 가까움)", Prefs.NEAR_RSSI, -90, -45, 1, -67, v -> v + " dBm");
        slider(cAuto, "이탈 기준 세기 (이 값 미만이면 이탈 후보)", Prefs.FAR_RSSI, -100, -75, 1, -85, v -> v + " dBm");
        slider(cAuto, "근접 유지 시간 (가까움 판정 전 대기)", Prefs.NEAR_HOLD_MS, 500, 5000, 250, 1500, v -> String.format(Locale.ROOT, "%.2f초", v / 1000.0));
        slider(cAuto, "이탈 판정 시간 (비콘이 끊긴 뒤 대기)", Prefs.FAR_TIMEOUT_S, 3, 30, 1, 8, v -> v + "초");
        slider(cAuto, "자동 잠금 지연 (이탈 후 잠금까지)", Prefs.LOCK_DELAY_S, 0, 15, 1, 3, v -> v + "초");
        slider(cAuto, "명령 최소 간격 (연속 명령 방지)", Prefs.COOLDOWN_S, 5, 60, 1, 10, v -> v + "초");
        root.addView(cAuto);

        // Auxiliary beacon decision rules
        root.addView(sectionTitle("보조 비콘 판정"));
        LinearLayout cAuxSet = card();
        switchRow(cAuxSet, "접근 보조 사용 (보조 비콘이 가까우면 열림 기준을 잠깐 낮춤)", Prefs.AUX_APPROACH_ON, true);
        TextView tA1 = tv("기준 이상으로 연속 2번 잡히면 4초간 켜지고, 열림 기준을 8 dB 낮춥니다. 공장 기본 식별값 iBeacon은 접근 보조에서 제외됩니다.", 12, SUB, false);
        tA1.setPadding(0, 0, 0, dp(4));
        cAuxSet.addView(tA1);
        slider(cAuxSet, "접근 보조 기준 (이 값 이상이면 보조 비콘 근접)", Prefs.AUX_NEAR_RSSI, -85, -45, 1, -62, v -> v + " dBm");
        switchRow(cAuxSet, "이탈 보류 사용 (보조 비콘이 가까우면 자동 잠금 보류)", Prefs.AUX_HOLD_ON, true);
        TextView tA2 = tv("등록한 비콘 중 하나라도 이 값 이상이면 이탈 잠금을 보류합니다. 값이 클수록(−45) 아주 가까울 때만 보류합니다. 트렁크 작업 중 잠금 방지에 유용합니다.", 12, SUB, false);
        tA2.setPadding(0, 0, 0, dp(4));
        cAuxSet.addView(tA2);
        slider(cAuxSet, "이탈 보류 기준", Prefs.AUX_HOLD_RSSI, -90, -45, 1, -70, v -> v + " dBm");
        root.addView(cAuxSet);

        // Manual control
        root.addView(sectionTitle("수동 제어"));
        LinearLayout cManual = card();
        LinearLayout mRow = new LinearLayout(this);
        mRow.setOrientation(LinearLayout.HORIZONTAL);
        btnUnlock = button("문 열기 (해제)", Color.parseColor("#1F6FEB"), () -> sendCommand("UNLOCK"));
        btnLock = button("문 잠금", Color.parseColor("#24324A"), () -> sendCommand("LOCK"));
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l1.setMargins(0, 0, dp(8), 0);
        btnUnlock.setLayoutParams(l1);
        btnLock.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mRow.addView(btnUnlock);
        mRow.addView(btnLock);
        cManual.addView(mRow);
        tvManual = tv("최근 명령 없음", 13, SUB, false);
        tvManual.setPadding(0, dp(10), 0, 0);
        cManual.addView(tvManual);
        root.addView(cManual);

        // Logs
        root.addView(sectionTitle("최근 로그"));
        LinearLayout cLog = card();
        tvLogs = tv("로그 없음", 11.5f, SUB, false);
        tvLogs.setTypeface(Typeface.MONOSPACE);
        tvLogs.setTextIsSelectable(true);
        tvLogs.setLineSpacing(dp(3), 1f);
        tvLogs.setPadding(dp(12), dp(12), dp(12), dp(12));
        tvLogs.setBackground(Ui.inset(this));
        cLog.addView(tvLogs);
        root.addView(cLog);

        // Permissions / battery
        root.addView(sectionTitle("권한 · 배터리"));
        LinearLayout cPerm = card();
        tvPerms = tv("", 13, SUB, false);
        cPerm.addView(tvPerms);
        LinearLayout pRow = new LinearLayout(this);
        pRow.setOrientation(LinearLayout.HORIZONTAL);
        Button bPerm = button("권한 요청", Color.parseColor("#24324A"), this::requestMissingPermissions);
        Button bBat = button("배터리 최적화 예외", Color.parseColor("#24324A"), this::requestBatteryExemption);
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p1.setMargins(0, dp(8), dp(8), 0);
        bPerm.setLayoutParams(p1);
        bBat.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams b2 = (LinearLayout.LayoutParams) bBat.getLayoutParams();
        b2.setMargins(0, dp(8), 0, 0);
        pRow.addView(bPerm);
        pRow.addView(bBat);
        cPerm.addView(pRow);
        if (Build.VERSION.SDK_INT >= 29) {
            Button bBg = button("위치 '항상 허용' 설정 (화면 꺼짐·재부팅 대비)", Color.parseColor("#24324A"), this::requestBackgroundLocation);
            LinearLayout.LayoutParams bgLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bgLp.setMargins(0, dp(8), 0, 0);
            bBg.setLayoutParams(bgLp);
            cPerm.addView(bBg);
        }
        root.addView(cPerm);

        // App info / update
        root.addView(sectionTitle("앱 정보 · 업데이트"));
        LinearLayout cInfo = card();
        tvAppInfo = tv("현재 버전 v" + UpdateManager.currentVersionName(this) + " (코드 " + UpdateManager.currentVersionCode(this) + ")", 13, SUB, false);
        cInfo.addView(tvAppInfo);
        Button bCheckUpd = button("업데이트 확인", Color.parseColor("#24324A"), () -> checkForUpdate(true, true));
        LinearLayout.LayoutParams cup = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cup.setMargins(0, dp(8), 0, 0);
        bCheckUpd.setLayoutParams(cup);
        cInfo.addView(bCheckUpd);
        root.addView(cInfo);

        // Guide
        root.addView(sectionTitle("사용 방법"));
        LinearLayout cGuide = card();
        TextView guide = tv("1) 헤드유닛에 링크락 릴레이(com.cseini.bydsniffer)가 설치·실행 중이어야 합니다.\n"
                + "2) 헤드유닛의 '폰과 동기화' QR을 위 'QR 코드 스캔으로 연동'으로 비추면 연결됩니다.\n"
                + "※ 릴레이 비콘을 받으려면 블루투스와 함께 위치 권한이 필요합니다(안드로이드 정책). 위치 정보는 수집·전송하지 않습니다.\n"
                + "3) 'BLE 감시 서비스'를 켜면 인터넷 없이 근접 시 문 열림, 이탈 시 문 잠금이 동작합니다.\n"
                + "4) 휴대폰이 차 밖으로 충분히 멀어진 뒤 잠기며, 방금 잠근 뒤 15초 안에는 다시 열지 않습니다.\n"
                + "5) 차 문이 열려 있거나 차가 움직이는 중에는 해제 명령을 보내지 않습니다.\n"
                + "※ 문이 잠기지 않을 때: 로그의 '실패' 메시지를 확인하고, 릴레이 로그(차 화면)에서 씨라7 DOORLOCK 응답을 확인하세요.", 13, SUB, false);
        guide.setLineSpacing(dp(4), 1f);
        cGuide.addView(guide);
        root.addView(cGuide);

        return scroll;
    }

    // ===================== update =====================

    private void checkForUpdate(boolean force, boolean manual) {
        if (manual && tvAppInfo != null) tvAppInfo.setTextColor(ACCENT);
        UpdateManager.checkAsync(this, force, (info, hasUpdate, error) -> {
            if (tvAppInfo != null) {
                tvAppInfo.setTextColor(SUB);
                StringBuilder sb = new StringBuilder("현재 버전 v").append(UpdateManager.currentVersionName(this))
                        .append(" (코드 ").append(UpdateManager.currentVersionCode(this)).append(")");
                if (error != null) sb.append("\n업데이트 확인: ").append(error);
                else if (hasUpdate && info != null) sb.append("\n새 버전 v").append(info.versionName).append(" 사용 가능");
                else sb.append("\n최신 버전을 쓰고 있습니다");
                long last = Prefs.sp(this).getLong(Prefs.UPDATE_LAST_CHECK, 0L);
                if (last > 0) sb.append(" · 마지막 확인 ").append(new SimpleDateFormat("MM-dd HH:mm", Locale.KOREA).format(new Date(last)));
                tvAppInfo.setText(sb.toString());
            }
            if (hasUpdate && info != null) showUpdateCard(info);
            if (manual && !hasUpdate && error == null) Toast.makeText(this, "최신 버전입니다", Toast.LENGTH_SHORT).show();
        });
    }

    private void showUpdateCard(UpdateManager.Info info) {
        if (cUpdate == null) return;
        if (updateInfo == null || info.versionCode >= updateInfo.versionCode) updateInfo = info;
        cUpdate.setVisibility(View.VISIBLE);
        tvUpdateTitle.setText("새 버전 v" + info.versionName + " 사용 가능 (현재 v" + UpdateManager.currentVersionName(this) + ")");
        tvUpdateNotes.setText(info.notes == null || info.notes.trim().isEmpty() ? "업데이트 내용이 없습니다." : info.notes.trim());
        if (!updating) tvUpdateStatus.setText("Wi-Fi 환경에서 받는 것을 권장합니다");
        if (btnUpdateNow != null) btnUpdateNow.setEnabled(!updating);
    }

    private void startUpdateFromUi() {
        if (updating) return;
        if (updateInfo == null) {
            Toast.makeText(this, "업데이트 정보를 먼저 확인해 주세요", Toast.LENGTH_SHORT).show();
            return;
        }
        File done = UpdateManager.apkFile(this);
        if (UpdateManager.canInstall(this) && done.exists() && done.length() > 0
                && (updateInfo.size <= 0 || done.length() == updateInfo.size)) {
            if (tvUpdateStatus != null) tvUpdateStatus.setText("설치 화면 여는 중…");
            UpdateManager.install(this, done, new UpdateManager.DownloadCb() {
                @Override
                public void onProgress(int percent) {
                }

                @Override
                public void onDone(boolean ok, String message) {
                    if (!ok && tvUpdateStatus != null) tvUpdateStatus.setText(message);
                }
            });
            return;
        }
        updating = true;
        if (btnUpdateNow != null) btnUpdateNow.setEnabled(false);
        if (tvUpdateStatus != null) tvUpdateStatus.setText("업데이트 준비 중…");
        UpdateManager.startUpdate(this, updateInfo, new UpdateManager.DownloadCb() {
            @Override
            public void onProgress(int percent) {
                if (tvUpdateStatus != null) tvUpdateStatus.setText("다운로드 중… " + percent + "%");
            }

            @Override
            public void onDone(boolean ok, String message) {
                updating = false;
                if (tvUpdateStatus == null) return;
                tvUpdateStatus.setText(ok ? "다운로드 완료 — 설치 화면에서 '업데이트'를 누르세요" : message);
                if (btnUpdateNow != null) {
                    btnUpdateNow.setEnabled(true);
                    btnUpdateNow.setText(ok ? "다시 설치 화면 열기" : "지금 업데이트");
                }
            }
        });
    }

    private void resumePendingUpdate() {
        String pending = Prefs.str(this, Prefs.UPDATE_PENDING_JSON, "");
        if (pending.isEmpty() || updating) return;
        if (!UpdateManager.canInstall(this)) return;
        UpdateManager.Info info = UpdateManager.parse(pending);
        Prefs.put(this, Prefs.UPDATE_PENDING_JSON, "");
        if (info == null) return;
        updateInfo = info;
        showUpdateCard(info);
        startUpdateFromUi();
    }

    // ===================== pairing =====================

    private String currentVin() {
        String vin = etVin.getText().toString().trim().toUpperCase(Locale.ROOT);
        if (!vin.equals(etVin.getText().toString())) etVin.setText(vin);
        return vin;
    }

    private void doBydLogin() {
        try {
            startActivityForResult(new Intent(this, BydLoginActivity.class), 92);
        } catch (Throwable t) {
            Toast.makeText(this, "로그인 화면을 열 수 없어요: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void doQrScan() {
        try {
            startActivityForResult(new Intent(this, QrScanActivity.class), 91);
        } catch (Throwable t) {
            Toast.makeText(this, "카메라 화면을 열 수 없어요: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 92 && resultCode == RESULT_OK && data != null) {
            String vin = data.getStringExtra(BydLoginActivity.EXTRA_VIN);
            if (vin != null) vin = vin.trim().toUpperCase(Locale.ROOT);
            if (Protocol.isValidVin(vin)) {
                etVin.setText(vin);
                Prefs.put(this, Prefs.VIN, vin);
                Toast.makeText(this, "BYD 계정에서 VIN을 가져왔어요: " + vin, Toast.LENGTH_SHORT).show();
                refreshPairInfo();
            } else {
                Toast.makeText(this, "가져온 VIN 형식이 올바르지 않아요", Toast.LENGTH_SHORT).show();
            }
        }
        if (requestCode == 91 && resultCode == RESULT_OK && data != null) {
            String raw = data.getStringExtra(QrScanActivity.EXTRA_RAW);
            RelayPairing.Result r = RelayPairing.parsePairCode(raw);
            if (r.ok) {
                String vin = currentVin();
                if (!r.zp && !Protocol.isValidVin(vin) && Protocol.isValidVin(r.devId)) {
                    vin = r.devId.toUpperCase(Locale.ROOT);
                    etVin.setText(vin);
                }
                if (Protocol.isValidVin(vin)) Prefs.put(this, Prefs.VIN, vin);
                onPaired(r);
            } else {
                tvPairInfo.setTextColor(RED);
                tvPairInfo.setText("QR 코드 오류: " + r.message);
            }
        }
    }

    private void doMdnsPair() {
        String vin = currentVin();
        if (!Protocol.isValidVin(vin)) {
            tvPairInfo.setTextColor(RED);
            tvPairInfo.setText("Wi-Fi 동기화에는 VIN 17자리가 필요합니다 (I/O/Q 제외).\nVIN 없이 연동하려면 위의 'QR 코드 스캔'을 사용하세요.");
            return;
        }
        Prefs.put(this, Prefs.VIN, vin);
        btnSync.setEnabled(false);
        btnManualPair.setEnabled(false);
        btnCode.setEnabled(false);
        tvPairInfo.setTextColor(AMBER);
        tvPairInfo.setText("릴레이 검색 중…\n헤드유닛에서 '폰과 동기화'를 누르고, 폰이 차 Wi-Fi/핫스팟에 연결되어 있는지 확인하세요. (최대 55초)");
        RelayPairing.pairViaMdns(getApplicationContext(), vin, new RelayPairing.Callback() {
            @Override
            public void onProgress(String msg) {
                tvPairInfo.setTextColor(AMBER);
                tvPairInfo.setText(msg + "\n" + RelayPairing.getLastDebug());
            }

            @Override
            public void onResult(RelayPairing.Result r) {
                btnSync.setEnabled(true);
                btnManualPair.setEnabled(true);
                btnCode.setEnabled(true);
                if (r.ok) {
                    onPaired(r);
                } else {
                    Prefs.put(MainActivity.this, Prefs.PAIR_LAST_DEBUG, r.debug);
                    tvPairInfo.setTextColor(RED);
                    tvPairInfo.setText("동기화 실패: " + r.message + (r.debug.isEmpty() ? "" : "\n" + r.debug));
                }
            }
        });
    }

    private void doManualPair() {
        String vin = currentVin();
        if (!Protocol.isValidVin(vin)) {
            tvPairInfo.setTextColor(RED);
            tvPairInfo.setText("IP 동기화에는 VIN 17자리가 필요합니다 (I/O/Q 제외).\nVIN 없이 연동하려면 위의 'QR 코드 스캔'을 사용하세요.");
            return;
        }
        String ip = etIp.getText().toString().trim();
        if (ip.isEmpty()) {
            tvPairInfo.setTextColor(RED);
            tvPairInfo.setText("릴레이 IP를 입력하세요 (예: 192.168.0.23).");
            return;
        }
        Prefs.put(this, Prefs.VIN, vin);
        Prefs.put(this, Prefs.LAST_RELAY_IP, ip);
        btnSync.setEnabled(false);
        btnManualPair.setEnabled(false);
        btnCode.setEnabled(false);
        tvPairInfo.setTextColor(AMBER);
        tvPairInfo.setText("수동 동기화 중… " + ip);
        new Thread(() -> {
            RelayPairing.Result r = RelayPairing.pairManual(ip, vin, new RelayPairing.Callback() {
                @Override
                public void onProgress(String msg) {
                    runOnUiThread(() -> {
                        tvPairInfo.setTextColor(AMBER);
                        tvPairInfo.setText(msg + "\n" + RelayPairing.getLastDebug());
                    });
                }

                @Override
                public void onResult(RelayPairing.Result result) {
                }
            });
            runOnUiThread(() -> {
                btnSync.setEnabled(true);
                btnManualPair.setEnabled(true);
                btnCode.setEnabled(true);
                if (r.ok) {
                    onPaired(r);
                } else {
                    Prefs.put(MainActivity.this, Prefs.PAIR_LAST_DEBUG, r.debug);
                    tvPairInfo.setTextColor(RED);
                    tvPairInfo.setText("동기화 실패: " + r.message + (r.debug.isEmpty() ? "" : "\n" + r.debug));
                }
            });
        }, "manual-pair").start();
    }

    private void doCodePair() {
        String code = etCode.getText().toString().trim();
        RelayPairing.Result r = RelayPairing.parsePairCode(code);
        if (r.ok) {
            onPaired(r);
            etCode.setText("");
        } else {
            tvPairInfo.setTextColor(RED);
            tvPairInfo.setText("코드 오류: " + r.message);
        }
    }

    private void onPaired(RelayPairing.Result r) {
        Prefs.put(this, Prefs.PAIR_DEV, r.devId);
        Prefs.put(this, Prefs.PAIR_KEY, r.key);
        Prefs.put(this, Prefs.PAIRED_AT, String.valueOf(System.currentTimeMillis()));
        Prefs.put(this, Prefs.PAIR_MODE, r.zp ? "zp" : "legacy");
        Prefs.putBool(this, Prefs.PAIR_VIN_SAVED, r.vinSaved);
        if (r.debug != null && !r.debug.isEmpty()) Prefs.put(this, Prefs.PAIR_LAST_DEBUG, r.debug);
        String toast = "릴레이와 동기화 완료";
        if (r.zp) toast += r.vinSaved ? " (ZP 모드 · VIN 저장됨)" : " (ZP 모드 · VIN 미저장)";
        Toast.makeText(this, toast, Toast.LENGTH_SHORT).show();
        if (AutoDoorService.running) sendService(AutoDoorService.ACTION_APPLY, null, false);
        refreshPairInfo();
    }

    private String shortKey(String s) {
        if (s == null) return "";
        return s.length() <= 10 ? s : s.substring(0, 10) + "…";
    }

    private void refreshPairInfo() {
        if (btnSync != null && !btnSync.isEnabled()) return;
        String key = Prefs.str(this, Prefs.PAIR_KEY, "");
        if (key.isEmpty()) {
            tvPairInfo.setTextColor(AMBER);
            tvPairInfo.setText("미등록 — VIN 입력 후 '릴레이와 동기화'로 등록하세요.");
        } else {
            String dev = Prefs.str(this, Prefs.PAIR_DEV, "");
            String at = Prefs.str(this, Prefs.PAIRED_AT, "");
            String when = "";
            try {
                if (!at.isEmpty()) when = new SimpleDateFormat("MM-dd HH:mm", Locale.KOREA).format(new Date(Long.parseLong(at)));
            } catch (Throwable ignored) {
            }
            boolean zp = "zp".equals(Prefs.str(this, Prefs.PAIR_MODE, ""));
            boolean vinSaved = Prefs.bool(this, Prefs.PAIR_VIN_SAVED, false);
            String vin = Prefs.str(this, Prefs.VIN, "");
            StringBuilder sb = new StringBuilder();
            sb.append("등록됨 · ").append(zp ? "ZP car " : "devId ").append(shortKey(dev))
                    .append(" · 키 지문 ").append(Protocol.keyFingerprint(key))
                    .append("\n등록 시각: ").append(when.isEmpty() ? "-" : when)
                    .append(" · VIN ").append(vin.isEmpty() ? "미입력(QR 연동)" : shortKey(vin));
            if (zp) {
                sb.append("\n모드: ZP(릴레이 서버 등록형)");
                if (vinSaved) sb.append(" · 릴레이에 VIN 저장됨 ✓");
                else if (!vin.isEmpty()) sb.append(" · 릴레이 저장 VIN 기준으로 비콘 동작");
            }
            tvPairInfo.setTextColor(GREEN);
            tvPairInfo.setText(sb.toString());
        }
    }

    // ===================== permissions =====================

    private String[] missingPermissions() {
        return Perms.missing(this, true);
    }

    private boolean hasAllPermissions() {
        return missingPermissions().length == 0;
    }

    private void requestMissingPermissions() {
        String[] miss = missingPermissions();
        if (miss.length == 0) {
            Toast.makeText(this, "필요한 권한이 모두 허용되어 있습니다", Toast.LENGTH_SHORT).show();
            refreshPerms();
            return;
        }
        requestPermissions(miss, 77);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refreshPerms();
        if (requestCode != 77) return;
        if (!hasAllPermissions()) {
            Toast.makeText(this, "권한이 없으면 BLE 감시를 켤 수 없습니다", Toast.LENGTH_SHORT).show();
        } else if (AutoDoorService.running) {
            // Restart as a foreground service so it picks up the newly granted location access.
            sendService(AutoDoorService.ACTION_APPLY, null, true);
        }
    }

    /** "Allow all the time" — lets detection keep working with the screen off and after a reboot. */
    private void requestBackgroundLocation() {
        if (Build.VERSION.SDK_INT < 29 || Perms.backgroundLocation(this)) {
            Toast.makeText(this, "위치 '항상 허용'이 이미 설정되어 있습니다", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!Perms.fineLocation(this)) {
            Toast.makeText(this, "먼저 '권한 요청'으로 위치 권한을 허용해 주세요", Toast.LENGTH_SHORT).show();
            requestMissingPermissions();
            return;
        }
        Toast.makeText(this, "위치 권한을 '항상 허용'으로 바꿔 주세요", Toast.LENGTH_LONG).show();
        try {
            requestPermissions(new String[]{Perms.BG_LOCATION}, 78);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {
            }
        }
    }

    private void refreshPerms() {
        if (tvPerms == null) return;
        boolean bt = Perms.bluetooth(this);
        boolean loc = Perms.fineLocation(this);
        boolean notif = Perms.notifications(this);
        String bat = "";
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) bat = pm.isIgnoringBatteryOptimizations(getPackageName()) ? " · 배터리 최적화 예외 ✓" : " · 배터리 최적화 예외 필요";
        } catch (Throwable ignored) {
        }
        String locLine = !loc ? "필요 ✗ (없으면 릴레이 비콘이 잡히지 않아요)"
                : Perms.backgroundLocation(this) ? "항상 허용 ✓"
                : "앱 사용 중에만 허용 — 화면 꺼짐·재부팅 후에도 동작하려면 '항상 허용' 권장";
        if (loc && !Perms.locationEnabled(this)) locLine += "\n⚠ 폰의 위치(GPS) 설정이 꺼져 있습니다 — 켜야 비콘을 받을 수 있어요";
        tvPerms.setText("블루투스 권한: " + (bt ? "허용 ✓" : "필요 ✗")
                + "\n위치 권한(비콘 수신): " + locLine
                + "\n알림 권한: " + (notif ? "허용 ✓" : "필요 ✗") + bat);

        if (swService != null) {
            boolean on = Prefs.serviceOn(this);
            if (swService.isChecked() != on) {
                rebuilding = true;
                swService.setChecked(on);
                rebuilding = false;
            }
        }
    }

    private void requestBatteryExemption() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
                Toast.makeText(this, "이미 배터리 최적화 예외로 설정되어 있습니다", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable ignored) {
                Toast.makeText(this, "설정 화면을 열 수 없습니다", Toast.LENGTH_SHORT).show();
            }
        }
    }

    // ===================== service control =====================

    private void startForegroundServiceCompat(Intent i) {
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Throwable t) {
            Toast.makeText(this, "서비스 시작 실패: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopServiceCompat() {
        try {
            if (AutoDoorService.running) startService(new Intent(this, AutoDoorService.class).setAction(AutoDoorService.ACTION_STOP));
        } catch (Throwable ignored) {
        }
    }

    private void sendService(String action, String cmd, boolean ensureFg) {
        Intent i = new Intent(this, AutoDoorService.class).setAction(action);
        if (cmd != null) i.putExtra(AutoDoorService.EXTRA_CMD, cmd);
        try {
            if (AutoDoorService.ACTION_STOP.equals(action)) {
                if (AutoDoorService.running) startService(i);
                return;
            }
            boolean fg = ensureFg || !AutoDoorService.running;
            if (fg && Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Throwable t) {
            Toast.makeText(this, "서비스 호출 실패: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void applySettings() {
        if (AutoDoorService.running) sendService(AutoDoorService.ACTION_APPLY, null, false);
    }

    private void sendCommand(String cmd) {
        if (!Prefs.isPaired(this)) {
            Toast.makeText(this, "먼저 릴레이와 연동하세요 (QR 코드 스캔)", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!hasAllPermissions()) {
            Toast.makeText(this, "블루투스·위치 권한을 먼저 허용하세요", Toast.LENGTH_SHORT).show();
            requestMissingPermissions();
            return;
        }
        sendService(AutoDoorService.ACTION_CMD, cmd, false);
    }

    // ===================== periodic refresh =====================

    private void refreshUi() {
        boolean run = AutoDoorService.running;
        if (tvService != null) {
            if (run) {
                tvService.setText("● BLE 감시 실행 중 · " + (AutoDoorService.scanning ? "스캔 중" : "스캔 대기")
                        + (Prefs.bool(this, Prefs.AUTO_UNLOCK, true) || Prefs.bool(this, Prefs.AUTO_LOCK, true) ? " · 자동화 ON" : " · 자동화 OFF"));
                tvService.setTextColor(GREEN);
            } else {
                tvService.setText("○ BLE 감시 중지");
                tvService.setTextColor(SUB);
            }
        }

        long wall = System.currentTimeMillis();
        long age = AutoDoorService.lastBeaconAt == 0 ? -1 : wall - AutoDoorService.lastBeaconAt;
        boolean recent = age >= 0 && age < 10000;

        if (tvPhase != null) {
            if (!run) {
                tvPhase.setText("서비스 꺼짐");
                tvPhase.setTextColor(SUB);
            } else if (AutoDoorService.lastBeaconAt == 0) {
                tvPhase.setText("릴레이 신호 대기 중…");
                tvPhase.setTextColor(AMBER);
            } else if ("NEAR".equals(AutoDoorService.phase)) {
                tvPhase.setText("가까움 (NEAR)");
                tvPhase.setTextColor(GREEN);
            } else {
                tvPhase.setText("멀리 있음 (FAR)");
                tvPhase.setTextColor(TEXT);
            }
        }

        if (tvDetail != null) {
            if (!run) {
                tvDetail.setText("서비스를 켜면 실시간 근접 상태가 표시됩니다.");
            } else {
                String ageStr = AutoDoorService.lastBeaconAt == 0 ? "수신 없음" : (age < 60000 ? String.format(Locale.ROOT, "%.1f초 전", age / 1000.0) : "오래됨");
                String rssi = AutoDoorService.lastBeaconAt == 0 ? "-" : (AutoDoorService.lastRssi + " dBm");
                String smooth = AutoDoorService.lastBeaconAt == 0 ? "-" : (AutoDoorService.smoothRssi + " dBm");
                String lock = AutoDoorService.lastBeaconAt == 0 ? "알 수 없음" : Protocol.describeLockState(AutoDoorService.lastMinor, age < 15000);
                String uuid = AutoDoorService.beaconUuid;
                if (uuid.length() > 8) uuid = uuid.substring(0, 8) + "…";
                String scan = AutoDoorService.scanError == null || AutoDoorService.scanError.isEmpty() ? "" : ("\n스캔: " + AutoDoorService.scanError);
                tvDetail.setText("RSSI " + rssi + " · 평활 " + smooth + " · " + ageStr
                        + "\n비콘 문 상태: " + lock
                        + "\nmajor 0x" + String.format(Locale.ROOT, "%04X", AutoDoorService.lastMajor)
                        + " · minor 0x" + String.format(Locale.ROOT, "%04X", AutoDoorService.lastMinor)
                        + "\n릴레이 " + (AutoDoorService.relayAddr == null || AutoDoorService.relayAddr.isEmpty() ? "미발견" : AutoDoorService.relayAddr)
                        + " · 비콘 " + (uuid.isEmpty() ? "-" : uuid) + scan);
            }
        }

        if (tvLogs != null) {
            List<String> logs = AutoDoorService.getLogs();
            if (logs.isEmpty()) {
                tvLogs.setText("로그 없음");
            } else {
                StringBuilder sb = new StringBuilder();
                int n = 0;
                for (int i = logs.size() - 1; i >= 0 && n < 10; i--, n++) {
                    sb.append(logs.get(i)).append('\n');
                }
                tvLogs.setText(sb.toString().trim());
            }
        }

        if (tvManual != null) {
            if (AutoDoorService.lastCommandResultAt > 0) {
                String tm = new SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(new Date(AutoDoorService.lastCommandResultAt));
                boolean fail = AutoDoorService.lastCommandResult.contains("실패") || AutoDoorService.lastCommandResult.contains("없") || AutoDoorService.lastCommandResult.contains("오류");
                tvManual.setTextColor(fail ? RED : GREEN);
                tvManual.setText("최근 명령: " + AutoDoorService.lastCommandResult + " (" + tm + ")");
            } else {
                tvManual.setTextColor(SUB);
                tvManual.setText("최근 명령 없음");
            }
        }

        try {
            List<AuxBeacon> auxList = AuxBeacon.load(this);
            Map<String, int[]> sig = new HashMap<>();
            long nowMs = System.currentTimeMillis();
            for (AuxBeacon b : auxList) {
                AutoDoorService.AuxSignal s = AutoDoorService.getAuxSignal(b.key);
                if (s != null && s.lastSeen > 0) {
                    long ageMs = Math.max(0, nowMs - s.lastSeen);
                    sig.put(b.key, new int[]{s.smooth, (int) Math.min(Integer.MAX_VALUE, ageMs)});
                }
            }
            if (carDiagram != null) carDiagram.setData(auxList, sig);
            if (tvAuxSummary != null) tvAuxSummary.setText(buildAuxSummary(auxList, sig));
        } catch (Throwable ignored) {
        }

        refreshPairInfo();
        refreshPerms();
    }

    private String buildAuxSummary(List<AuxBeacon> auxList, Map<String, int[]> sig) {
        if (auxList == null || auxList.isEmpty()) {
            return "등록된 보조 비콘이 없습니다.\n'보조 비콘 등록·측정'에서 차에 붙인 태그를 등록하고 설치 위치를 표시하세요.";
        }
        StringBuilder sb = new StringBuilder();
        AuxBeacon strongest = null;
        int strongestRssi = Integer.MIN_VALUE;
        boolean hasFront = false, hasRear = false;
        int frontBest = Integer.MIN_VALUE, rearBest = Integer.MIN_VALUE;
        int liveCount = 0, placedCount = 0;
        for (AuxBeacon b : auxList) {
            if (b.slot != null && !b.slot.isEmpty() && !AuxBeacon.isTrunkSlot(b.slot)) placedCount++;
            int[] s = sig.get(b.key);
            boolean live = s != null && s[1] <= 5000;
            sb.append(live ? "● " : "○ ").append(b.displayName()).append(" · ").append(AuxBeacon.slotLabel(b.slot));
            if (live) {
                sb.append(" · ").append(s[0]).append(" dBm · ").append(String.format(Locale.ROOT, "%.1f초 전", s[1] / 1000.0));
                liveCount++;
            } else {
                sb.append(" · 신호 없음");
            }
            if (b.factoryDefault) sb.append(" · 공장 기본(보류 전용)");
            if (b.memo != null && !b.memo.isEmpty()) sb.append(" · ").append(b.memo);
            sb.append("\n");

            boolean front = AuxBeacon.isFrontSlot(b.slot);
            boolean rear = AuxBeacon.isRearSlot(b.slot);
            if (front) hasFront = true;
            if (rear) hasRear = true;
            if (live) {
                if (s[0] > strongestRssi) {
                    strongestRssi = s[0];
                    strongest = b;
                }
                if (front && s[0] > frontBest) frontBest = s[0];
                if (rear && s[0] > rearBest) rearBest = s[0];
            }
        }
        if (placedCount >= 3 && strongest != null) {
            sb.append("내 위치 추정: ").append(AuxBeacon.slotLabel(strongest.slot)).append(" 근처 (가장 강한 비콘 기준)\n");
        } else if (auxList.size() < 3) {
            sb.append("비콘을 3개 이상 등록하고 자리를 정하면 내 위치를 대략 보여 줘요.\n");
        }
        if (hasFront && hasRear) {
            if (frontBest > Integer.MIN_VALUE && rearBest > Integer.MIN_VALUE) {
                int delta = rearBest - frontBest;
                String dir = delta >= 4 ? "뒤쪽이 더 가까움 (뒤에서 접근)" : delta <= -4 ? "앞쪽이 더 가까움 (앞에서 접근)" : "앞/뒤 신호 비슷";
                sb.append("뒤−앞 = ").append(delta >= 0 ? "+" : "").append(delta).append(" dB · ").append(dir).append("\n");
            } else {
                sb.append("뒤−앞 방향 판정: 앞/뒤 비콘 신호를 기다리는 중\n");
            }
        } else {
            sb.append("앞쪽과 뒤쪽에 비콘이 하나 이상씩 있어야 뒤−앞 값을 셀 수 있어요.");
        }
        return sb.toString().trim();
    }
}
