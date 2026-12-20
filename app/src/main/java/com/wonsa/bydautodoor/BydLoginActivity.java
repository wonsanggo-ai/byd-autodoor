package com.wonsa.bydautodoor;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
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

import java.util.List;

public class BydLoginActivity extends Activity {
    public static final String EXTRA_VIN = "vin";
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

    private TextView tvStatus, tvVehStatus, tvSession;
    private EditText etEmail, etPass;
    private Button btnLogin, btnLoad, btnLogout;
    private LinearLayout loginBox, sessionBox, vehBox;
    private boolean busy = false;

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

    private Button button(String text, int bg, Runnable onClick) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(Color.WHITE);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(dp(10));
        b.setBackground(g);
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setMinHeight(dp(44));
        b.setOnClickListener(v -> onClick.run());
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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, dp(32));
        scroll.addView(root);

        root.addView(tv("BYD 계정 로그인", 24, TEXT, true));
        TextView sub = tv("BYD 클라우드 계정으로 로그인해 내 차량(VIN)을 자동으로 불러옵니다. 비밀번호는 저장하지 않아요.", 13, SUB, false);
        sub.setPadding(0, dp(4), 0, dp(14));
        root.addView(sub);

        // Login / session card
        LinearLayout c = card();
        loginBox = new LinearLayout(this);
        loginBox.setOrientation(LinearLayout.VERTICAL);
        loginBox.addView(tv("BYD 아이디 (이메일 또는 전화번호)", 13, SUB, false));
        etEmail = edit("예: name@example.com", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        String savedEmail = Prefs.str(this, Prefs.BYD_EMAIL, "");
        etEmail.setText(savedEmail);
        loginBox.addView(etEmail);
        loginBox.addView(tv("BYD 비밀번호", 13, SUB, false));
        etPass = edit("비밀번호", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        loginBox.addView(etPass);
        btnLogin = button("로그인하고 내 차량 불러오기", Color.parseColor("#1F6FEB"), this::doLogin);
        LinearLayout.LayoutParams lpLogin = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpLogin.setMargins(0, dp(6), 0, 0);
        btnLogin.setLayoutParams(lpLogin);
        loginBox.addView(btnLogin);
        c.addView(loginBox);

        sessionBox = new LinearLayout(this);
        sessionBox.setOrientation(LinearLayout.VERTICAL);
        tvSession = tv("", 13, GREEN, false);
        sessionBox.addView(tvSession);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        btnLoad = button("내 차량 불러오기", Color.parseColor("#1F6FEB"), this::doLoadVehicles);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l1.setMargins(0, dp(10), dp(6), 0);
        btnLoad.setLayoutParams(l1);
        btnLogout = button("로그아웃", Color.parseColor("#24324A"), this::doLogout);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l2.setMargins(0, dp(10), 0, 0);
        btnLogout.setLayoutParams(l2);
        row.addView(btnLoad);
        row.addView(btnLogout);
        sessionBox.addView(row);
        c.addView(sessionBox);

        tvStatus = tv("", 13, SUB, false);
        tvStatus.setPadding(0, dp(8), 0, 0);
        c.addView(tvStatus);
        root.addView(c);

        // Vehicles card
        LinearLayout cVeh = card();
        cVeh.addView(tv("내 차량", 14, ACCENT, true));
        tvVehStatus = tv("로그인하면 차량 목록이 여기에 표시됩니다. 차량을 누르면 VIN이 자동 입력됩니다.", 13, SUB, false);
        tvVehStatus.setPadding(0, dp(4), 0, dp(4));
        cVeh.addView(tvVehStatus);
        vehBox = new LinearLayout(this);
        vehBox.setOrientation(LinearLayout.VERTICAL);
        cVeh.addView(vehBox);
        root.addView(cVeh);

        TextView hint = tv("차량 목록이 안 나오거나 로그인이 실패해도 괜찮아요 — 메인 화면에서 VIN을 직접 입력하거나 QR 코드로 릴레이를 연동할 수 있습니다.", 12, SUB, false);
        root.addView(hint);

        setContentView(scroll);
        refreshMode();
        if (BydCloudClient.isLoggedIn(this)) {
            doLoadVehicles();
        }
    }

    private void refreshMode() {
        boolean logged = BydCloudClient.isLoggedIn(this);
        loginBox.setVisibility(logged ? View.GONE : View.VISIBLE);
        sessionBox.setVisibility(logged ? View.VISIBLE : View.GONE);
        if (logged) {
            String uid = Prefs.str(this, Prefs.BYD_UID, "");
            String email = Prefs.str(this, Prefs.BYD_EMAIL, "");
            tvSession.setText("로그인됨 · " + (email.isEmpty() ? "BYD 계정" : email) + " · uid " + (uid.length() > 10 ? uid.substring(0, 10) + "…" : uid));
        }
    }

    private void setBusy(boolean b) {
        busy = b;
        if (btnLogin != null) btnLogin.setEnabled(!b);
        if (btnLoad != null) btnLoad.setEnabled(!b);
    }

    private void doLogin() {
        if (busy) return;
        String email = etEmail.getText().toString().trim();
        String pass = etPass.getText().toString();
        if (email.isEmpty()) {
            tvStatus.setTextColor(RED);
            tvStatus.setText("BYD 아이디를 입력하세요.");
            return;
        }
        if (pass.isEmpty()) {
            tvStatus.setTextColor(RED);
            tvStatus.setText("BYD 비밀번호를 입력하세요.");
            return;
        }
        setBusy(true);
        tvStatus.setTextColor(AMBER);
        tvStatus.setText("BYD 로그인 중…");
        new Thread(() -> {
            BydCloudClient client = new BydCloudClient(getApplicationContext());
            BydCloudClient.LoginResult r = client.login(email, pass);
            if (!r.ok) {
                String err = r.error == null ? "" : r.error;
                String hint;
                if (err.startsWith("3004")) hint = "BYD 계정이 잠겼어요. BYD 앱에서 잠금을 풀고 다시 시도하세요.";
                else if (err.startsWith("3002") || err.startsWith("3001")) hint = "아이디 또는 비밀번호가 일치하지 않아요.";
                else if (err.startsWith("1001") || err.startsWith("500")) hint = "BYD 서버가 로그인 요청을 거부했어요(서비스 오류). 잠시 후 다시 시도하세요.";
                else hint = "아이디·비밀번호와 BYD 앱 계정 상태를 확인하세요.";
                runOnUiThread(() -> {
                    setBusy(false);
                    tvStatus.setTextColor(RED);
                    tvStatus.setText("로그인 실패: " + err + "\n" + hint);
                });
                return;
            }
            BydCloudClient.saveSession(getApplicationContext(), client, email);
            final String uid = r.userId;
            runOnUiThread(() -> {
                etPass.setText("");
                refreshMode();
                tvStatus.setTextColor(GREEN);
                tvStatus.setText("로그인 성공 · 차량 목록을 불러오는 중…");
            });
            loadVehiclesWith(client, uid);
        }, "byd-login").start();
    }

    private void doLoadVehicles() {
        if (busy) return;
        setBusy(true);
        tvStatus.setTextColor(AMBER);
        tvStatus.setText("차량 목록을 불러오는 중…");
        new Thread(() -> loadVehiclesWith(BydCloudClient.fromPrefs(getApplicationContext()), Prefs.str(this, Prefs.BYD_UID, "")), "byd-vehicles").start();
    }

    private void loadVehiclesWith(BydCloudClient client, String uid) {
        try {
            List<BydCloudClient.Vehicle> vehicles = client.fetchVehicles();
            runOnUiThread(() -> {
                setBusy(false);
                tvStatus.setTextColor(GREEN);
                tvStatus.setText("차량 " + vehicles.size() + "대를 불러왔어요 (uid " + (uid.length() > 10 ? uid.substring(0, 10) + "…" : uid) + ")");
                showVehicles(vehicles);
            });
        } catch (Throwable t) {
            runOnUiThread(() -> {
                setBusy(false);
                tvStatus.setTextColor(RED);
                tvStatus.setText("차량 목록 불러오기 실패: " + t.getMessage() + "\n(세션이 만료됐다면 로그아웃 후 다시 로그인하세요)");
                tvVehStatus.setTextColor(RED);
                tvVehStatus.setText("차량 목록을 가져오지 못했습니다.");
            });
        }
    }

    private void showVehicles(List<BydCloudClient.Vehicle> vehicles) {
        vehBox.removeAllViews();
        if (vehicles.isEmpty()) {
            tvVehStatus.setTextColor(AMBER);
            tvVehStatus.setText("등록된 차량이 없습니다. BYD 앱에 차량이 연결돼 있는지 확인하세요.");
            return;
        }
        tvVehStatus.setTextColor(SUB);
        tvVehStatus.setText("차량을 누르면 메인 화면 VIN에 자동 입력됩니다:");
        for (BydCloudClient.Vehicle v : vehicles) {
            Button b = button(v.vin + (v.name.isEmpty() ? "" : " · " + v.name), Color.parseColor("#24324A"), () -> {
                Intent out = new Intent();
                out.putExtra(EXTRA_VIN, v.vin);
                setResult(RESULT_OK, out);
                Toast.makeText(BydLoginActivity.this, "VIN을 입력했어요: " + v.vin, Toast.LENGTH_SHORT).show();
                finish();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(6), 0, 0);
            b.setLayoutParams(lp);
            vehBox.addView(b);
        }
    }

    private void doLogout() {
        if (busy) return;
        BydCloudClient.clearSession(this);
        vehBox.removeAllViews();
        tvVehStatus.setTextColor(SUB);
        tvVehStatus.setText("로그인하면 차량 목록이 여기에 표시됩니다. 차량을 누르면 VIN이 자동 입력됩니다.");
        tvStatus.setText("");
        refreshMode();
    }
}
