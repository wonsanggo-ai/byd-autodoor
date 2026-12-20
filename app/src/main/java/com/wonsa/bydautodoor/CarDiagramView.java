package com.wonsa.bydautodoor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Top-down car diagram that shows where auxiliary beacons are placed around the car. */
public class CarDiagramView extends View {
    public interface SlotListener {
        void onSlotPicked(String slotCode);
    }

    private static final int C_BODY = Color.parseColor("#1A2C49");
    private static final int C_STROKE = Color.parseColor("#3B5A88");
    private static final int C_GLASS = Color.parseColor("#0A1322");
    private static final int C_TEXT = Color.parseColor("#EEF3FB");
    private static final int C_SUB = Color.parseColor("#8FA4C0");
    private static final int C_ACCENT = Color.parseColor("#4C9AFF");
    private static final int C_GREEN = Color.parseColor("#35D07F");
    private static final int C_GREY = Color.parseColor("#2E3F5A");
    private static final int C_AMBER = Color.parseColor("#F5B23C");

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    private boolean pickMode = false;
    private String pickSlot = "";
    private SlotListener slotListener;
    private List<AuxBeacon> beacons = new ArrayList<>();
    private Map<String, int[]> signals = new HashMap<>();

    public CarDiagramView(Context c) {
        super(c);
        init();
    }

    public CarDiagramView(Context c, AttributeSet a) {
        super(c, a);
        init();
    }

    private void init() {
        tp.setTextAlign(Paint.Align.CENTER);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void setData(List<AuxBeacon> list, Map<String, int[]> sig) {
        this.beacons = list == null ? new ArrayList<>() : list;
        this.signals = sig == null ? new HashMap<>() : sig;
        invalidate();
    }

    public void setPickMode(boolean pick, String selected, SlotListener l) {
        this.pickMode = pick;
        this.pickSlot = selected == null ? "" : selected;
        this.slotListener = l;
        invalidate();
    }

    public void setPickSlot(String slot) {
        this.pickSlot = slot == null ? "" : slot;
        invalidate();
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private float[] carRect(int w, int h) {
        float cw = Math.min(w * 0.42f, dp(150));
        float ch = h * 0.70f;
        float left = (w - cw) / 2f;
        float top = (h - ch) / 2f;
        return new float[]{left, top, left + cw, top + ch};
    }

    private float[] slotPoint(String slot, int w, int h) {
        float[] r = carRect(w, h);
        float cx = (r[0] + r[2]) / 2f;
        float off = dp(44);
        switch (slot) {
            case "FL":
                return new float[]{r[0] - off, r[1] + dp(30)};
            case "FC":
                return new float[]{cx, r[1] - dp(34)};
            case "FR":
                return new float[]{r[2] + off, r[1] + dp(30)};
            case "RL":
                return new float[]{r[0] - off, r[3] - dp(30)};
            case "RC":
                return new float[]{cx, r[3] + dp(34)};
            case "RR":
                return new float[]{r[2] + off, r[3] - dp(30)};
            case "TRUNK":
                return new float[]{cx, r[3] - dp(48)};
            default:
                return new float[]{cx, (r[1] + r[3]) / 2f};
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = dp(300);
        int hm = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY);
        super.onMeasure(widthMeasureSpec, hm);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        float[] r = carRect(w, h);
        float left = r[0], top = r[1], right = r[2], bottom = r[3];
        float cx = (left + right) / 2f;
        float cw = right - left;
        float ch = bottom - top;

        // orientation labels
        tp.setTypeface(Ui.font(true));
        tp.setLetterSpacing(0.12f);
        tp.setTextSize(dp(10));
        tp.setColor(Color.parseColor("#6F8FBF"));
        canvas.drawText("앞", cx, dp(15), tp);
        canvas.drawText("뒤", cx, h - dp(4), tp);
        tp.setLetterSpacing(0f);

        // soft floor shadow under the car
        p.setStyle(Paint.Style.FILL);
        p.setShader(new android.graphics.RadialGradient(cx, (top + bottom) / 2f, Math.max(cw, ch) * 0.72f,
                new int[]{0x33103260, 0x00000000}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawOval(new RectF(left - cw * 0.38f, top - dp(6), right + cw * 0.38f, bottom + dp(6)), p);
        p.setShader(null);

        // wheels
        p.setColor(Color.parseColor("#070C15"));
        float ww = dp(11), wh = ch * 0.18f;
        canvas.drawRoundRect(new RectF(left - ww * 0.5f, top + ch * 0.16f, left + ww * 0.5f, top + ch * 0.16f + wh), dp(5), dp(5), p);
        canvas.drawRoundRect(new RectF(right - ww * 0.5f, top + ch * 0.16f, right + ww * 0.5f, top + ch * 0.16f + wh), dp(5), dp(5), p);
        canvas.drawRoundRect(new RectF(left - ww * 0.5f, bottom - ch * 0.16f - wh, left + ww * 0.5f, bottom - ch * 0.16f), dp(5), dp(5), p);
        canvas.drawRoundRect(new RectF(right - ww * 0.5f, bottom - ch * 0.16f - wh, right + ww * 0.5f, bottom - ch * 0.16f), dp(5), dp(5), p);

        // body (satin gradient)
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(left, top, right, bottom,
                new int[]{Color.parseColor("#223A60"), Color.parseColor("#162643"), Color.parseColor("#101C31")},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(left, top, right, bottom), dp(26), dp(26), p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.4f));
        p.setColor(C_STROKE);
        canvas.drawRoundRect(new RectF(left, top, right, bottom), dp(26), dp(26), p);
        // inner contour highlight
        p.setStrokeWidth(dp(1));
        p.setColor(0x33FFFFFF);
        canvas.drawRoundRect(new RectF(left + dp(4), top + dp(4), right - dp(4), bottom - dp(4)), dp(22), dp(22), p);
        // headlight hints
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.parseColor("#5B82C4"));
        canvas.drawRoundRect(new RectF(left + cw * 0.10f, top + dp(3), left + cw * 0.30f, top + dp(6.5f)), dp(2), dp(2), p);
        canvas.drawRoundRect(new RectF(right - cw * 0.30f, top + dp(3), right - cw * 0.10f, top + dp(6.5f)), dp(2), dp(2), p);

        // windshield
        p.setStyle(Paint.Style.FILL);
        p.setColor(C_GLASS);
        path.reset();
        path.moveTo(left + cw * 0.13f, top + ch * 0.18f);
        path.lineTo(right - cw * 0.13f, top + ch * 0.18f);
        path.lineTo(right - cw * 0.22f, top + ch * 0.30f);
        path.lineTo(left + cw * 0.22f, top + ch * 0.30f);
        path.close();
        canvas.drawPath(path, p);
        // rear window
        path.reset();
        path.moveTo(left + cw * 0.20f, top + ch * 0.70f);
        path.lineTo(right - cw * 0.20f, top + ch * 0.70f);
        path.lineTo(right - cw * 0.14f, top + ch * 0.80f);
        path.lineTo(left + cw * 0.14f, top + ch * 0.80f);
        path.close();
        canvas.drawPath(path, p);
        // roof
        p.setShader(new LinearGradient(left, top + ch * 0.34f, right, top + ch * 0.66f,
                new int[]{Color.parseColor("#223A61"), Color.parseColor("#172846")}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(left + cw * 0.20f, top + ch * 0.34f, right - cw * 0.20f, top + ch * 0.66f), dp(10), dp(10), p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1));
        p.setColor(0x22FFFFFF);
        canvas.drawRoundRect(new RectF(left + cw * 0.20f, top + ch * 0.34f, right - cw * 0.20f, top + ch * 0.66f), dp(10), dp(10), p);

        if (pickMode) {
            drawPickSlots(canvas, w, h);
            return;
        }

        if (beacons.isEmpty()) {
            tp.setTypeface(Typeface.DEFAULT);
            tp.setTextSize(dp(12));
            tp.setColor(C_SUB);
            canvas.drawText("보조 비콘을 등록하면 설치 위치가", cx, top + ch * 0.47f, tp);
            canvas.drawText("여기에 표시됩니다", cx, top + ch * 0.47f + dp(16), tp);
            return;
        }

        // group beacons per slot with slight offset
        Map<String, List<AuxBeacon>> bySlot = new HashMap<>();
        for (AuxBeacon b : beacons) {
            String slot = b.slot == null || b.slot.isEmpty() ? "NONE" : b.slot;
            List<AuxBeacon> l = bySlot.get(slot);
            if (l == null) {
                l = new ArrayList<>();
                bySlot.put(slot, l);
            }
            l.add(b);
        }
        for (Map.Entry<String, List<AuxBeacon>> e : bySlot.entrySet()) {
            String slot = e.getKey();
            if ("NONE".equals(slot)) continue;
            float[] pt = slotPoint(slot, w, h);
            List<AuxBeacon> list = e.getValue();
            float total = list.size();
            for (int i = 0; i < list.size(); i++) {
                float dx = (i - (total - 1) / 2f) * dp(46);
                drawMarker(canvas, pt[0] + dx, pt[1], slot, list.get(i));
            }
        }
        // unplaced beacons note
        List<AuxBeacon> unplaced = bySlot.get("NONE");
        if (unplaced != null && !unplaced.isEmpty()) {
            tp.setTypeface(Typeface.DEFAULT);
            tp.setTextSize(dp(11));
            tp.setColor(C_AMBER);
            canvas.drawText("자리 미지정 비콘 " + unplaced.size() + "개", cx, h - dp(18), tp);
        }
    }

    private void drawPickSlots(Canvas canvas, int w, int h) {
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setTextSize(dp(11));
        for (int i = 0; i < AuxBeacon.SLOT_CODES.length; i++) {
            String code = AuxBeacon.SLOT_CODES[i];
            String label = AuxBeacon.SLOT_LABELS[i];
            float[] pt = slotPoint(code, w, h);
            boolean sel = code.equals(pickSlot);
            float rad = dp("TRUNK".equals(code) ? 19 : 21);
            if (sel) {
                p.setStyle(Paint.Style.FILL);
                p.setShader(new android.graphics.RadialGradient(pt[0], pt[1], rad * 1.7f,
                        new int[]{0x664C9AFF, 0x00000000}, new float[]{0.45f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawCircle(pt[0], pt[1], rad * 1.7f, p);
                p.setShader(null);
            }
            p.setStyle(Paint.Style.FILL);
            if (sel) {
                p.setShader(new LinearGradient(pt[0], pt[1] - rad, pt[0], pt[1] + rad,
                        new int[]{Color.parseColor("#5AA8FF"), Color.parseColor("#2470E8")}, null, Shader.TileMode.CLAMP));
                canvas.drawCircle(pt[0], pt[1], rad, p);
                p.setShader(null);
            } else {
                p.setColor(Color.parseColor("#1B2B46"));
                canvas.drawCircle(pt[0], pt[1], rad, p);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sel ? dp(2.2f) : dp(1.2f));
            p.setColor(sel ? Color.WHITE : Color.parseColor("#35507A"));
            canvas.drawCircle(pt[0], pt[1], rad, p);
            tp.setColor(sel ? Color.WHITE : C_TEXT);
            canvas.drawText(label, pt[0], pt[1] - dp(2), tp);
            tp.setTypeface(Ui.font(false));
            tp.setTextSize(dp(9));
            tp.setColor(sel ? Color.parseColor("#DCEBFF") : C_SUB);
            canvas.drawText(code, pt[0], pt[1] + dp(10), tp);
            tp.setTypeface(Ui.font(true));
            tp.setTextSize(dp(11));
        }
        tp.setTypeface(Typeface.DEFAULT);
        tp.setTextSize(dp(12));
        tp.setColor(C_SUB);
        float cx = w / 2f;
        canvas.drawText("그림에서 비콘을 설치한 자리를 탭하세요", cx, getHeight() - dp(6), tp);
    }

    private void drawMarker(Canvas canvas, float x, float y, String slot, AuxBeacon b) {
        int[] sig = signals.get(b.key);
        boolean live = sig != null && sig.length >= 2 && sig[1] <= 5000;
        int rssi = sig != null && sig.length >= 1 ? sig[0] : -127;
        int ring;
        int top;
        int bottom;
        if (!live) {
            ring = Color.parseColor("#3B5175");
            top = Color.parseColor("#34486A");
            bottom = Color.parseColor("#243450");
        } else if (rssi >= -65) {
            ring = Color.parseColor("#A9F0CE");
            top = Color.parseColor("#33B77A");
            bottom = Color.parseColor("#177A4E");
        } else {
            ring = Color.parseColor("#9CC8FF");
            top = Color.parseColor("#3D8AF5");
            bottom = Color.parseColor("#1C5FC4");
        }

        // slot label above
        tp.setTypeface(Ui.font(false));
        tp.setTextSize(dp(9));
        tp.setColor(C_SUB);
        canvas.drawText(AuxBeacon.slotLabel(slot), x, y - dp(28), tp);

        // soft glow behind live markers
        if (live) {
            p.setStyle(Paint.Style.FILL);
            p.setShader(new android.graphics.RadialGradient(x, y, dp(31), new int[]{Ui.alpha(ring, 0.30f), 0x00000000}, new float[]{0.5f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(x, y, dp(31), p);
            p.setShader(null);
        }
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(x, y - dp(21), x, y + dp(21), new int[]{top, bottom}, null, Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, dp(21), p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.6f));
        p.setColor(ring);
        canvas.drawCircle(x, y, dp(21), p);

        tp.setTypeface(Ui.font(true));
        tp.setTextSize(dp(10));
        tp.setColor(Color.WHITE);
        String nm = b.displayName();
        if (nm.length() > 5) nm = nm.substring(0, 5) + "…";
        canvas.drawText(nm, x, y - dp(1), tp);
        tp.setTypeface(Ui.font(false));
        tp.setTextSize(dp(9.5f));
        tp.setColor(live ? Color.parseColor("#EAF4FF") : C_SUB);
        canvas.drawText(live ? String.format(Locale.ROOT, "%d dBm", rssi) : "신호 없음", x, y + dp(12), tp);
        tp.setTextSize(dp(10));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!pickMode) return super.onTouchEvent(event);
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            int w = getWidth(), h = getHeight();
            for (String code : AuxBeacon.SLOT_CODES) {
                float[] pt = slotPoint(code, w, h);
                float dx = event.getX() - pt[0], dy = event.getY() - pt[1];
                if (dx * dx + dy * dy <= dp(32) * dp(32)) {
                    pickSlot = code;
                    invalidate();
                    if (slotListener != null) slotListener.onSlotPicked(code);
                    return true;
                }
            }
        }
        return true;
    }
}
